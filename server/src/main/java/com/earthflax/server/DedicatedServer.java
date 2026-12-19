package com.earthflax.server;

import com.earthflax.common.identity.AvatarConfig;
import com.earthflax.common.identity.UsernameValidation;
import com.earthflax.common.networking.ServerAddress;
import com.earthflax.common.physics.PlayerBody;
import com.earthflax.common.physics.PlayerPhysics;
import com.earthflax.common.player.PlayerState;
import com.earthflax.common.player.PlayerSummary;
import com.earthflax.common.player.ServerRole;
import com.earthflax.common.protocol.Packet;
import com.earthflax.common.protocol.PacketCodec;
import com.earthflax.common.protocol.Protocol;
import com.earthflax.common.protocol.ProtocolException;
import com.earthflax.common.security.IdentityCredential;
import com.earthflax.common.server.ServerConfig;
import com.earthflax.common.server.ServerSecrets;
import com.earthflax.common.world.Brick;
import com.earthflax.common.world.Checkpoint;
import com.earthflax.common.world.SpawnPoint;
import com.earthflax.common.world.WorldData;
import com.earthflax.common.world.WorldIO;
import com.earthflax.common.world.WorldTemplates;
import com.earthflax.networking.LanAnnouncement;
import com.earthflax.networking.LanBeacon;
import com.earthflax.networking.ServerStatus;
import com.earthflax.server.hoster.ServerProfile;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Authoritative earthflax game server.
 *
 * <p>Threading model: one accept thread, one reader thread per connection and
 * one tick thread (20 Hz). Reader threads only decode frames and enqueue them;
 * all game state (players, physics, world edits, moderation) is mutated by the
 * tick thread alone, so the server never trusts client-side state and needs no
 * fine-grained locking. Physics runs three fixed 1/60 s steps per tick.
 */
public final class DedicatedServer {

	public static final int MAX_PENDING_CONNECTIONS = 32;
	private static final int MAX_PACKETS_PER_TICK = 128;
	private static final long HANDSHAKE_TIMEOUT_MS = 10_000L;
	private static final long CHAT_COOLDOWN_MS = 450L;
	private static final long BUILD_COOLDOWN_MS = 20L;
	private static final UUID SERVER_SENDER = new UUID(0L, 0L);

	private final ServerProfile profile;
	private final ServerLog log;
	private final String runId = UUID.randomUUID().toString();
	private final ConcurrentHashMap<UUID, ClientConnection> players = new ConcurrentHashMap<>();
	private final ConcurrentLinkedQueue<ClientConnection> accepted = new ConcurrentLinkedQueue<>();
	private final List<ClientConnection> pending = new ArrayList<>();
	private final ConcurrentLinkedQueue<String> consoleQueue = new ConcurrentLinkedQueue<>();
	private final AtomicInteger pendingCount = new AtomicInteger();
	private final Object lifecycleLock = new Object();

	private volatile boolean running;
	private volatile boolean stopRequested;
	private volatile ServerSocket serverSocket;
	private volatile Thread acceptThread;
	private volatile Thread tickThread;
	private volatile LanBeacon beacon;
	private volatile long startTimeMs;
	private volatile long worldSavedAtMs;
	private volatile int tickNumber;
	private volatile WorldData world;

	public DedicatedServer(ServerProfile profile, ServerLog log) {
		if (profile == null || log == null) {
			throw new IllegalArgumentException("profile and log are required");
		}
		this.profile = profile;
		this.log = log;
	}

	public ServerProfile profile() {
		return profile;
	}

	public ServerLog log() {
		return log;
	}

	public ServerConfig config() {
		return profile.config();
	}

	public WorldData world() {
		return world;
	}

	public boolean isRunning() {
		return running;
	}

	public int port() {
		ServerSocket s = serverSocket;
		return s != null && s.isBound() ? s.getLocalPort() : config().port();
	}

	public long uptimeSeconds() {
		return running ? Math.max(0L, (System.currentTimeMillis() - startTimeMs) / 1000L) : 0L;
	}

	// ------------------------------------------------------------------
	// Lifecycle
	// ------------------------------------------------------------------

	/** Binds the port, loads the world and starts all server threads. */
	public void start() throws IOException {
		synchronized (lifecycleLock) {
			if (running) {
				throw new IllegalStateException("server is already running");
			}
			stopRequested = false;
			world = loadOrCreateWorld();
			ServerSocket socket = new ServerSocket();
			socket.setReuseAddress(true);
			try {
				socket.bind(new InetSocketAddress(config().port()), 50);
			} catch (IOException e) {
				try {
					socket.close();
				} catch (IOException ignored) {
					// ignore
				}
				throw new IOException("cannot bind port " + config().port() + " (" + e.getMessage() + ")", e);
			}
			serverSocket = socket;
			startTimeMs = System.currentTimeMillis();
			worldSavedAtMs = startTimeMs;
			tickNumber = 0;
			running = true;

			acceptThread = new Thread(this::acceptLoop, "earthflax-accept-" + profile.id());
			acceptThread.setDaemon(true);
			tickThread = new Thread(this::tickLoop, "earthflax-tick-" + profile.id());
			tickThread.setDaemon(true);

			if (config().lanDiscovery()) {
				try {
					LanBeacon b = new LanBeacon(this::buildAnnouncement);
					b.start();
					beacon = b;
				} catch (SocketException e) {
					log.warn("LAN discovery disabled: " + e.getMessage());
				}
			}
			tickThread.start();
			acceptThread.start();
			log.info("Server '" + config().name() + "' started on port " + config().port() + " (world '"
				+ world.name() + "', " + world.brickCount() + " bricks, mode " + config().gameMode()
				+ ", max " + config().maxPlayers() + " players)");
		}
	}

	/** Requests a graceful stop and waits for the tick thread to save and clean up. */
	public void stop() {
		Thread tick;
		synchronized (lifecycleLock) {
			if (!running && tickThread == null) {
				return;
			}
			stopRequested = true;
			running = false;
			ServerSocket s = serverSocket;
			if (s != null) {
				try {
					s.close();
				} catch (IOException ignored) {
					// ignore
				}
			}
			tick = tickThread;
		}
		if (tick != null && tick != Thread.currentThread()) {
			tick.interrupt();
			try {
				tick.join(5000);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}

	private WorldData loadOrCreateWorld() throws IOException {
		Path file = profile.worldFile();
		if (Files.isRegularFile(file)) {
			try {
				WorldData loaded = WorldIO.load(file);
				log.info("Loaded world '" + loaded.name() + "' from " + file.getFileName() + " (" + loaded.brickCount() + " bricks)");
				return loaded;
			} catch (IOException e) {
				log.warn("World file " + file.getFileName() + " is unreadable (" + e.getMessage() + "); using a template");
			}
		}
		String worldName = config().world();
		WorldData fresh = WorldTemplates.create(worldName);
		fresh.name(worldName);
		Path parent = file.toAbsolutePath().getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		WorldIO.save(file, fresh);
		log.info("Created world '" + fresh.name() + "' (" + fresh.brickCount() + " bricks)");
		return fresh;
	}

	private void tickLoop() {
		long tickNanos = 1_000_000_000L / Protocol.TICK_RATE;
		long nextTick = System.nanoTime();
		long lastPingMs = 0L;
		long lastAutoSaveMs = System.currentTimeMillis();
		try {
			while (running && !stopRequested) {
				long nowMs = System.currentTimeMillis();
				try {
					runTick(nowMs);
				} catch (RuntimeException e) {
					log.error("Tick failed: " + e);
				}
				if (nowMs - lastPingMs >= 2000L) {
					lastPingMs = nowMs;
					sendPings();
				}
				long autoSaveInterval = config().autoSaveMinutes() * 60_000L;
				if (nowMs - lastAutoSaveMs >= autoSaveInterval) {
					lastAutoSaveMs = nowMs;
					saveWorld("auto-save");
				}
				nextTick += tickNanos;
				long sleepNanos = nextTick - System.nanoTime();
				if (sleepNanos > 0) {
					Thread.sleep(sleepNanos / 1_000_000L, (int) (sleepNanos % 1_000_000L));
				} else if (sleepNanos < -tickNanos * 10) {
					nextTick = System.nanoTime();
				}
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} finally {
			cleanup();
		}
	}

	private void cleanup() {
		synchronized (lifecycleLock) {
			if (!running && tickThread == null) {
				return;
			}
			running = false;
			stopRequested = true;
			LanBeacon b = beacon;
			beacon = null;
			if (b != null) {
				b.close();
			}
			ServerSocket s = serverSocket;
			if (s != null) {
				try {
					s.close();
				} catch (IOException ignored) {
					// ignore
				}
			}
			for (ClientConnection c : new ArrayList<>(accepted)) {
				c.close();
			}
			accepted.clear();
			for (ClientConnection c : new ArrayList<>(pending)) {
				c.close();
			}
			pending.clear();
			pendingCount.set(0);
			for (ClientConnection c : new ArrayList<>(players.values())) {
				c.send(new Packet.Disconnect("Server shutting down"));
				c.close();
			}
			players.clear();
			saveWorld("server stop");
			log.info("Server '" + config().name() + "' stopped");
			tickThread = null;
			acceptThread = null;
		}
	}

	// ------------------------------------------------------------------
	// Networking threads
	// ------------------------------------------------------------------

	private void acceptLoop() {
		while (running) {
			ServerSocket ss = serverSocket;
			if (ss == null) {
				break;
			}
			try {
				Socket socket = ss.accept();
				if (!running) {
					socket.close();
					break;
				}
				socket.setTcpNoDelay(true);
				ClientConnection conn;
				try {
					conn = new ClientConnection(socket);
				} catch (IOException e) {
					try {
						socket.close();
					} catch (IOException ignored) {
						// ignore
					}
					continue;
				}
				int total = players.size() + pendingCount.get() + accepted.size();
				int maxSockets = Math.max(16, config().maxPlayers() * 2 + 32);
				if (total >= maxSockets || pendingCount.get() + accepted.size() >= MAX_PENDING_CONNECTIONS) {
					conn.send(new Packet.HelloReject(Protocol.REJECT_SERVER_FULL, "Server is busy, try again shortly."));
					conn.close();
					continue;
				}
				accepted.add(conn);
				Thread reader = new Thread(() -> readLoop(conn), "earthflax-conn-" + conn.remotePort);
				reader.setDaemon(true);
				reader.start();
			} catch (IOException e) {
				if (!running) {
					break;
				}
				log.warn("Accept failed: " + e.getMessage());
			}
		}
	}

	private void readLoop(ClientConnection conn) {
		try {
			while (conn.open && running) {
				Packet packet = PacketCodec.readFrame(conn.in);
				if (packet == null) {
					break;
				}
				conn.lastActivityMs = System.currentTimeMillis();
				if (!conn.consumedHello) {
					if (packet instanceof Packet.StatusRequest) {
						conn.send(buildStatusPacket());
						continue;
					}
					if (!(packet instanceof Packet.Hello)) {
						if (!(packet instanceof Packet.Disconnect)) {
							conn.send(new Packet.HelloReject(Protocol.REJECT_BAD_IDENTITY, "Expected HELLO"));
						}
						break;
					}
					if (!conn.inbox.offer(packet)) {
						break;
					}
					conn.consumedHello = true;
					continue;
				}
				if (packet instanceof Packet.Disconnect) {
					break;
				}
				if (conn.inbox.size() >= 512) {
					log.warn("Dropping " + conn.remoteIp + ": packet flood");
					break;
				}
				conn.inbox.offer(packet);
			}
		} catch (ProtocolException e) {
			// Malformed packet protection: drop the connection without touching game state.
			if (running) {
				log.warn("Dropped connection from " + conn.remoteIp + ": malformed packet (" + e.getMessage() + ")");
			}
		} catch (IOException e) {
			// Connection lost / timed out at socket level; the tick thread cleans up.
		} finally {
			conn.close();
		}
	}

	// ------------------------------------------------------------------
	// Tick processing (single-threaded game logic)
	// ------------------------------------------------------------------

	private void runTick(long nowMs) {
		ClientConnection fresh;
		while ((fresh = accepted.poll()) != null) {
			pending.add(fresh);
			pendingCount.set(pending.size());
		}
		processPending(nowMs);
		String command;
		while ((command = consoleQueue.poll()) != null) {
			try {
				runCommand(null, command);
			} catch (RuntimeException e) {
				log.error("Console command failed: " + e.getMessage());
			}
		}
		processPlayers(nowMs);
		stepPhysics();
		checkpointsAndVoid();
		refreshPendingCount();
		// No need to tick further when stopping.
		if (stopRequested || !running) {
			return;
		}
		broadcastSnapshots();
	}

	private void refreshPendingCount() {
		pendingCount.set(pending.size());
	}

	private void processPending(long nowMs) {
		for (int i = pending.size() - 1; i >= 0; i--) {
			ClientConnection conn = pending.get(i);
			if (!conn.open) {
				pending.remove(i);
				continue;
			}
			if (!conn.consumedHello) {
				if (nowMs - conn.connectedAtMs > HANDSHAKE_TIMEOUT_MS) {
					conn.send(new Packet.HelloReject(Protocol.REJECT_TIMEOUT, "Handshake timed out"));
					conn.close();
					pending.remove(i);
				}
				continue;
			}
			Packet first = conn.inbox.poll();
			if (first == null) {
				continue;
			}
			pending.remove(i);
			if (first instanceof Packet.Hello hello) {
				handleHello(conn, hello, nowMs);
			} else {
				conn.close();
			}
		}
	}

	private void handleHello(ClientConnection conn, Packet.Hello hello, long nowMs) {
		ServerConfig cfg = config();
		if (hello.playerId() == null || hello.playerId().getMostSignificantBits() == 0L && hello.playerId().getLeastSignificantBits() == 0L) {
			reject(conn, Protocol.REJECT_BAD_IDENTITY, "Missing Player ID");
			return;
		}
		if (hello.clientVersion() == null || !Protocol.VERSION.equals(hello.clientVersion())) {
			reject(conn, Protocol.REJECT_VERSION, "This server runs " + Protocol.SERVER_SOFTWARE
				+ "; your client version '" + (hello.clientVersion() == null ? "?" : hello.clientVersion()) + "' is not compatible.");
			return;
		}
		String usernameError = UsernameValidation.check(hello.username());
		if (usernameError != null) {
			reject(conn, Protocol.REJECT_BAD_USERNAME, "Invalid username: " + usernameError);
			return;
		}
		String username = hello.username().trim();

		// Password first so unauthenticated clients cannot probe bans/lists.
		if (cfg.passwordRequired()) {
			ServerSecrets secrets = profile.secrets();
			if (!secrets.hasPassword()) {
				reject(conn, Protocol.REJECT_PASSWORD, "This server requires a password, but none is configured.");
				return;
			}
			if (!secrets.verifyPassword(hello.password() == null ? "" : hello.password())) {
				reject(conn, Protocol.REJECT_PASSWORD, "Wrong server password.");
				log.info("Rejected join from " + hello.playerId() + " (" + username + "): wrong password");
				return;
			}
		}

		UUID playerId = hello.playerId();
		BanList.Ban ban = profile.bans().activeBan(playerId, nowMs);
		if (ban != null) {
			String until = ban.permanent() ? "permanently" : "until " + Instant.ofEpochMilli(ban.expiresAtMs);
			reject(conn, Protocol.REJECT_BANNED, "You are banned " + until + ": " + ban.reason);
			return;
		}
		if (cfg.isBlacklisted(playerId, username)) {
			reject(conn, Protocol.REJECT_BANNED, "You are blacklisted from this server.");
			return;
		}
		if (cfg.isWhitelistEnabled() && !cfg.isWhitelisted(playerId, username)) {
			reject(conn, Protocol.REJECT_WHITELIST, "This server has a whitelist. Ask the owner to add your Player ID.");
			return;
		}
		if (players.size() >= cfg.maxPlayers()) {
			reject(conn, Protocol.REJECT_FULL, "The server is full (" + players.size() + "/" + cfg.maxPlayers() + ").");
			return;
		}
		if (players.containsKey(playerId)) {
			// Same Player ID connecting twice (e.g. a quick reconnect): drop the stale
			// session first so the returning player is not blocked by their own old name.
			ClientConnection old = players.get(playerId);
			if (old != null) {
				old.send(new Packet.Kicked("You joined from another connection."));
				dropPlayer(old, "Replaced by a newer connection", null);
			}
		}
		if (nameTaken(username, null)) {
			reject(conn, Protocol.REJECT_NAME_TAKEN, "The username '" + username + "' is already in use on this server. Change your username in Player Profile and try again.");
			return;
		}

		conn.playerId = playerId;
		conn.username = username;
		conn.role = ServerRole.PLAYER;
		conn.avatar = hello.avatar() == null ? new AvatarConfig() : hello.avatar().sanitized();
		conn.muted = false;
		conn.trusted = false;
		conn.joinedAtMs = nowMs;
		conn.lastActivityMs = nowMs;
		conn.body = PlayerBody.atSpawn(world.spawn());
		conn.respawnPoint = world.spawn();
		conn.checkpointName = "Spawn";
		conn.input = new ClientConnection.InputState(0, 0f, 0f, false, world.spawn().yaw(), 0f);
		conn.lastInputSeq = 0;
		players.put(playerId, conn);

		conn.send(new Packet.HelloOk(playerId, cfg.name(), cfg.motd(), world.name(), world.size(), cfg.gameMode(),
			Protocol.TICK_RATE, conn.role, Protocol.SERVER_SOFTWARE, nowMs, profile.secrets().fingerprint()));
		sendWorld(conn);
		conn.send(new Packet.PlayerList(summaries()));
		sendGameState(conn);
		broadcastExcept(conn, new Packet.PlayerJoin(conn.summary()));
		systemMessage(username + " joined the game.");
		log.info(username + " (" + playerId + ") joined from " + conn.remoteIp + ":" + conn.remotePort);
	}

	private void reject(ClientConnection conn, String code, String message) {
		conn.send(new Packet.HelloReject(code, message));
		conn.close();
	}

	private boolean nameTaken(String username, ClientConnection except) {
		for (ClientConnection c : players.values()) {
			if (c != except && c.username != null && c.username.equalsIgnoreCase(username)) {
				return true;
			}
		}
		return false;
	}

	private void processPlayers(long nowMs) {
		for (ClientConnection conn : new ArrayList<>(players.values())) {
			if (!players.containsKey(conn.playerId)) {
				continue;
			}
			if (!conn.open) {
				dropPlayer(conn, "Connection lost", null);
				continue;
			}
			int processed = 0;
			Packet packet;
			while (processed < MAX_PACKETS_PER_TICK && conn.open && (packet = conn.inbox.poll()) != null) {
				processed++;
				try {
					handlePacket(conn, packet, nowMs);
				} catch (RuntimeException e) {
					log.warn("Error handling " + packet.type() + " from " + conn.username + ": " + e.getMessage());
					conn.send(new Packet.Error("Server rejected the request: " + e.getMessage()));
				}
			}
			if (!players.containsKey(conn.playerId)) {
				continue;
			}
			if (!conn.open) {
				dropPlayer(conn, "Connection lost", null);
				continue;
			}
			if (nowMs - conn.lastActivityMs > Protocol.IDLE_TIMEOUT_SECONDS * 1000L) {
				conn.send(new Packet.Kicked("Timed out"));
				dropPlayer(conn, "Timed out", conn.username + " timed out.");
			}
		}
	}

	private void handlePacket(ClientConnection conn, Packet packet, long nowMs) {
		switch (packet) {
			case Packet.Input input -> {
				if (input.seq() < 0) {
					return;
				}
				float yaw = SpawnPoint.normalizeYaw(input.yaw());
				float pitch = PlayerBody.clampPitch(input.pitch());
				float mx = clamp(input.moveX(), -1f, 1f);
				float mz = clamp(input.moveZ(), -1f, 1f);
				float len = (float) Math.sqrt(mx * mx + mz * mz);
				if (len > 1f) {
					mx /= len;
					mz /= len;
				}
				conn.input = new ClientConnection.InputState(input.seq(), mx, mz, input.jump(), yaw, pitch);
				conn.lastInputSeq = input.seq();
			}
			case Packet.Chat chat -> handleChat(conn, chat.text(), nowMs);
			case Packet.PlaceBrick place -> handlePlace(conn, place.brick(), nowMs);
			case Packet.UpdateBrick update -> handleUpdate(conn, update.brick(), nowMs);
			case Packet.DeleteBrick delete -> handleDelete(conn, delete.brickId(), nowMs);
			case Packet.RequestWorld ignored -> sendWorld(conn);
			case Packet.Respawn ignored -> respawn(conn, false);
			case Packet.Report report -> handleReport(conn, report);
			case Packet.PlayerListRequest ignored -> conn.send(new Packet.PlayerList(summaries()));
			case Packet.AuthCredential auth -> handleCredential(conn, auth.token());
			case Packet.Ping ping -> conn.send(new Packet.Pong(ping.clientTimeNanos(), nowMs));
			case Packet.Pong pong -> conn.rttMs = Math.max(0L, Math.min(9999L, (System.nanoTime() - pong.clientTimeNanos()) / 1_000_000L));
			case Packet.StatusRequest ignored -> conn.send(buildStatusPacket());
			case Packet.Disconnect ignored -> conn.close();
			default -> {
				// Server-bound packets that make no sense after login are ignored.
			}
		}
	}

	private void handleChat(ClientConnection conn, String raw, long nowMs) {
		String text = raw == null ? "" : raw.trim();
		if (text.isEmpty()) {
			return;
		}
		if (text.length() > Protocol.MAX_CHAT_CHARS) {
			text = text.substring(0, Protocol.MAX_CHAT_CHARS);
		}
		if (text.startsWith("/")) {
			runCommand(conn, text);
			return;
		}
		if (conn.muted) {
			conn.send(new Packet.ChatMessage(SERVER_SENDER, "", "You are muted on this server.", Packet.ChatMessage.KIND_MODERATION));
			return;
		}
		if (!conn.role.canChat()) {
			conn.send(new Packet.Error("Guests cannot chat."));
			return;
		}
		if (nowMs - conn.lastChatAtMs < CHAT_COOLDOWN_MS) {
			conn.send(new Packet.Error("You are sending messages too quickly."));
			return;
		}
		conn.lastChatAtMs = nowMs;
		systemMessage(sanitizeChat(text, conn));
		broadcast(new Packet.ChatMessage(conn.playerId, conn.username, text, Packet.ChatMessage.KIND_PLAYER));
		log.info("CHAT " + conn.username + ": " + text);
	}

	private static String sanitizeChat(String text, ClientConnection conn) {
		return conn.username + ": " + text;
	}

	private boolean buildAllowed(ClientConnection conn, long nowMs) {
		if (!config().allowBuild()) {
			conn.send(new Packet.Error("Building is disabled on this server."));
			return false;
		}
		if (!conn.role.canBuild()) {
			conn.send(new Packet.Error("You do not have permission to build on this server."));
			return false;
		}
		if (nowMs - conn.lastBuildAtMs < BUILD_COOLDOWN_MS) {
			return false;
		}
		conn.lastBuildAtMs = nowMs;
		return true;
	}

	private void handlePlace(ClientConnection conn, Brick brick, long nowMs) {
		if (brick == null || !buildAllowed(conn, nowMs)) {
			return;
		}
		try {
			Brick stored = world.addBrick(brick.withId(0));
			broadcast(new Packet.BrickAdded(stored, world.revision()));
		} catch (IllegalArgumentException e) {
			conn.send(new Packet.Error("Invalid brick: " + e.getMessage()));
		}
	}

	private void handleUpdate(ClientConnection conn, Brick brick, long nowMs) {
		if (brick == null || !buildAllowed(conn, nowMs)) {
			return;
		}
		try {
			Brick stored = world.updateBrick(brick);
			broadcast(new Packet.BrickUpdated(stored, world.revision()));
		} catch (IllegalArgumentException e) {
			conn.send(new Packet.Error("Invalid brick edit: " + e.getMessage()));
		}
	}

	private void handleDelete(ClientConnection conn, int brickId, long nowMs) {
		if (!buildAllowed(conn, nowMs)) {
			return;
		}
		Brick removed = world.removeBrick(brickId);
		if (removed != null) {
			broadcast(new Packet.BrickRemoved(brickId, world.revision()));
		}
	}

	private void handleReport(ClientConnection conn, Packet.Report report) {
		String targetName = report.targetUsername() == null ? "" : report.targetUsername().trim();
		String reason = report.reason() == null || report.reason().isBlank() ? "No reason given" : report.reason().trim();
		if (reason.length() > Protocol.MAX_REASON_CHARS) {
			reason = reason.substring(0, Protocol.MAX_REASON_CHARS);
		}
		ClientConnection target = findPlayer(targetName);
		log.info("REPORT " + conn.username + " -> " + (target != null ? target.username : targetName) + ": " + reason);
		Packet.ChatMessage notice = new Packet.ChatMessage(SERVER_SENDER, "",
			"[Report] " + conn.username + " reported " + (target != null ? target.username : targetName) + ": " + reason,
			Packet.ChatMessage.KIND_MODERATION);
		for (ClientConnection c : players.values()) {
			if (c.role.canViewModerationInfo() && c != conn) {
				c.send(notice);
			}
		}
		conn.send(new Packet.ChatMessage(SERVER_SENDER, "",
			"Your report has been sent to the server moderators.", Packet.ChatMessage.KIND_MODERATION));
	}

	private void handleCredential(ClientConnection conn, String token) {
		if (conn.trusted || token == null || token.isBlank()) {
			return;
		}
		try {
			IdentityCredential.Claims claims = IdentityCredential.verify(profile.secrets().keyPair().getPublic(), token, Instant.now());
			if (!claims.playerId().equals(conn.playerId.toString())) {
				log.warn("Player " + conn.username + " presented a credential for another Player ID");
				conn.send(new Packet.ChatMessage(SERVER_SENDER, "", "Credential does not match your Player ID.", Packet.ChatMessage.KIND_MODERATION));
				return;
			}
			if (!profile.trusted().contains(conn.playerId)) {
				// Valid signature, but the owner has not trusted (or has revoked) this Player ID.
				return;
			}
			conn.trusted = true;
			broadcast(new Packet.PlayerTrusted(conn.playerId, true));
			systemMessage(conn.username + " joined with a verified, trusted identity.");
			log.info(conn.username + " verified with a signed credential");
		} catch (IdentityCredential.InvalidCredentialException e) {
			log.info("Credential from " + conn.username + " rejected: " + e.getMessage());
			conn.send(new Packet.ChatMessage(SERVER_SENDER, "", "Server credential check: " + e.getMessage(), Packet.ChatMessage.KIND_MODERATION));
		}
	}

	// ------------------------------------------------------------------
	// Physics, checkpoints, snapshots
	// ------------------------------------------------------------------

	private void stepPhysics() {
		for (int step = 0; step < Protocol.PHYSICS_STEPS_PER_TICK; step++) {
			for (ClientConnection conn : players.values()) {
				if (!conn.open) {
					continue;
				}
				ClientConnection.InputState in = conn.input;
				conn.body.yaw = in.yaw();
				conn.body.pitch = in.pitch();
				PlayerPhysics.step(world, conn.body, in.moveX(), in.moveZ(), in.jump(), PlayerPhysics.FIXED_DT);
			}
		}
	}

	private void checkpointsAndVoid() {
		List<Checkpoint> checkpoints = world.checkpoints();
		for (ClientConnection conn : players.values()) {
			if (!conn.open) {
				continue;
			}
			if (conn.body.y < PlayerPhysics.VOID_Y) {
				respawn(conn, true);
				continue;
			}
			for (Checkpoint cp : checkpoints) {
				float dx = conn.body.x - cp.x();
				float dy = conn.body.y - cp.y();
				float dz = conn.body.z - cp.z();
				if (dx * dx + dz * dz <= 2.5f * 2.5f && Math.abs(dy) <= 3f) {
					if (!cp.name().equals(conn.checkpointName)) {
						conn.respawnPoint = new SpawnPoint(cp.x(), cp.y(), cp.z(), conn.body.yaw);
						conn.checkpointName = cp.name();
						conn.send(new Packet.ChatMessage(SERVER_SENDER, "",
							"Checkpoint reached: " + cp.name(), Packet.ChatMessage.KIND_SYSTEM));
						sendGameState(conn);
						systemMessage(conn.username + " reached checkpoint: " + cp.name());
						log.info(conn.username + " reached checkpoint " + cp.name());
					}
					break;
				}
			}
		}
	}

	private void respawn(ClientConnection conn, boolean announce) {
		PlayerPhysics.respawn(conn.body, conn.respawnPoint);
		conn.input = new ClientConnection.InputState(conn.input.seq(), 0f, 0f, false, conn.respawnPoint.yaw(), 0f);
		if (announce) {
			conn.send(new Packet.ChatMessage(SERVER_SENDER, "",
				"You fell out of the world and were teleported to " + conn.checkpointName + ".", Packet.ChatMessage.KIND_SYSTEM));
		}
	}

	private void sendGameState(ClientConnection conn) {
		JsonObject root = new JsonObject();
		root.addProperty("gameMode", config().gameMode());
		JsonObject respawn = new JsonObject();
		respawn.addProperty("x", conn.respawnPoint.x());
		respawn.addProperty("y", conn.respawnPoint.y());
		respawn.addProperty("z", conn.respawnPoint.z());
		respawn.addProperty("yaw", conn.respawnPoint.yaw());
		root.add("respawn", respawn);
		root.addProperty("checkpoint", conn.checkpointName);
		root.addProperty("timeOfDay", world.timeOfDay());
		conn.send(new Packet.GameState(root.toString()));
	}

	private void broadcastSnapshots() {
		if (players.isEmpty()) {
			tickNumber++;
			return;
		}
		List<PlayerState> states = new ArrayList<>(players.size());
		for (ClientConnection c : players.values()) {
			states.add(c.state());
		}
		tickNumber++;
		List<PlayerState> immutable = List.copyOf(states);
		for (ClientConnection c : players.values()) {
			c.send(new Packet.Snapshot(tickNumber, c.lastInputSeq, immutable));
		}
	}

	private void sendPings() {
		for (ClientConnection c : players.values()) {
			c.send(new Packet.Ping(System.nanoTime()));
		}
	}

	private void sendWorld(ClientConnection conn) {
		conn.send(new Packet.WorldDataPacket(world.revision(), WorldIO.toJson(world)));
	}

	// ------------------------------------------------------------------
	// Player helpers
	// ------------------------------------------------------------------

	private void broadcast(Packet packet) {
		for (ClientConnection c : players.values()) {
			c.send(packet);
		}
	}

	private void broadcastExcept(ClientConnection except, Packet packet) {
		for (ClientConnection c : players.values()) {
			if (c != except) {
				c.send(packet);
			}
		}
	}

	private void systemMessage(String text) {
		broadcast(new Packet.ChatMessage(SERVER_SENDER, "", text, Packet.ChatMessage.KIND_SYSTEM));
	}

	private ClientConnection findPlayer(String username) {
		if (username == null) {
			return null;
		}
		String needle = username.trim();
		for (ClientConnection c : players.values()) {
			if (c.username != null && c.username.equalsIgnoreCase(needle)) {
				return c;
			}
		}
		return null;
	}

	private void dropPlayer(ClientConnection conn, String reason, String announcement) {
		if (conn.playerId == null || !players.remove(conn.playerId, conn)) {
			conn.close();
			return;
		}
		conn.close();
		broadcast(new Packet.PlayerLeave(conn.playerId, conn.username, reason));
		systemMessage(announcement == null ? conn.username + " left the game." : announcement);
		log.info(conn.username + " left: " + reason);
	}

	private List<PlayerSummary> summaries() {
		List<PlayerSummary> list = new ArrayList<>();
		for (ClientConnection c : players.values()) {
			list.add(c.summary());
		}
		list.sort(Comparator.comparingLong((PlayerSummary s) -> {
			ClientConnection c = players.get(s.playerId());
			return c == null ? 0L : c.joinedAtMs;
		}));
		return list;
	}

	/** Immutable view of an online player for the hoster / administration UI. */
	public record OnlinePlayer(UUID playerId, String username, ServerRole role, int pingMs, String ip,
		long connectedSeconds, boolean muted, boolean trusted, String checkpoint) {
	}

	public List<OnlinePlayer> onlinePlayers() {
		long now = System.currentTimeMillis();
		List<OnlinePlayer> list = new ArrayList<>();
		for (ClientConnection c : players.values()) {
			list.add(new OnlinePlayer(c.playerId, c.username, c.role, (int) c.rttMs, c.remoteIp,
				Math.max(0L, (now - c.joinedAtMs) / 1000L), c.muted, c.trusted, c.checkpointName));
		}
		list.sort(Comparator.comparing(OnlinePlayer::username, String.CASE_INSENSITIVE_ORDER));
		return list;
	}

	/** A consistent copy of the authoritative world state (for tests and tools). */
	public WorldData worldSnapshot() {
		WorldData w = world;
		return w == null ? null : w.copy();
	}

	// ------------------------------------------------------------------
	// Status and LAN announcement
	// ------------------------------------------------------------------

	public Packet.StatusResponse buildStatusPacket() {
		WorldData w = world;
		return new Packet.StatusResponse(config().name(), config().motd(), config().description(), players.size(),
			config().maxPlayers(), config().gameMode(), config().passwordRequired(), Protocol.SERVER_SOFTWARE,
			w == null ? config().world() : w.name(), w == null ? 0 : w.size(), uptimeSeconds(),
			config().isWhitelistEnabled());
	}

	public ServerStatus status() {
		WorldData w = world;
		return new ServerStatus(config().name(), config().description(), config().motd(),
			"localhost:" + port(), ":" + port(), players.size(), config().maxPlayers(), config().gameMode(),
			Protocol.SERVER_SOFTWARE, w == null ? config().world() : w.name(), w == null ? 0 : w.size(),
			config().passwordRequired(), config().isWhitelistEnabled(), uptimeSeconds(), -1, true, "direct");
	}

	private LanAnnouncement buildAnnouncement() {
		LanAnnouncement a = new LanAnnouncement();
		a.id = runId + ":" + port();
		a.name = config().name();
		a.description = config().description();
		a.motd = config().motd();
		a.port = port();
		a.players = players.size();
		a.maxPlayers = config().maxPlayers();
		a.gameMode = config().gameMode();
		a.version = Protocol.SERVER_SOFTWARE;
		WorldData w = world;
		a.world = w == null ? config().world() : w.name();
		a.worldSize = w == null ? 0 : w.size();
		a.passwordRequired = config().passwordRequired();
		a.whitelistOnly = config().isWhitelistEnabled();
		a.uptimeSeconds = uptimeSeconds();
		return a;
	}

	// ------------------------------------------------------------------
	// World saving
	// ------------------------------------------------------------------

	/** Saves the world file now. Only called from the tick thread (or during cleanup). */
	public boolean saveWorld(String reason) {
		WorldData w = world;
		if (w == null) {
			return false;
		}
		try {
			WorldIO.save(profile.worldFile(), w);
			worldSavedAtMs = System.currentTimeMillis();
			log.info("World saved (" + w.brickCount() + " bricks) - " + reason);
			broadcast(new Packet.WorldSaved(worldSavedAtMs, w.brickCount()));
			return true;
		} catch (IOException e) {
			log.error("Failed to save world: " + e.getMessage());
			return false;
		}
	}

	// ------------------------------------------------------------------
	// Console and chat commands
	// ------------------------------------------------------------------

	/** Queues a console command; it is executed on the next server tick. */
	public void handleConsoleCommand(String line) {
		if (line == null || line.isBlank()) {
			return;
		}
		String command = line.trim();
		if (command.startsWith("/")) {
			command = command.substring(1);
		}
		consoleQueue.add(command);
	}

	private void reply(ClientConnection actor, String message) {
		if (actor != null) {
			actor.send(new Packet.ChatMessage(SERVER_SENDER, "", message, Packet.ChatMessage.KIND_MODERATION));
		} else {
			log.info("CONSOLE: " + message);
		}
	}

	private void runCommand(ClientConnection actor, String line) {
		String trimmed = line.trim();
		if (trimmed.isEmpty()) {
			return;
		}
		if (trimmed.startsWith("/")) {
			trimmed = trimmed.substring(1).trim();
		}
		String[] parts = trimmed.split("\\s+");
		String cmd = parts[0].toLowerCase(Locale.ROOT);
		String[] args = new String[parts.length - 1];
		System.arraycopy(parts, 1, args, 0, args.length);
		ServerRole actorRole = actor == null ? ServerRole.OWNER : actor.role;
		String actorName = actor == null ? "Console" : actor.username;

		switch (cmd) {
			case "help" -> reply(actor, "Commands: /players, /kick <player> [reason], /ban <player> [reason], /tempban <player> <minutes> [reason], /unban <uuid>, /banid <uuid> [reason], /bans, /mute <player>, /unmute <player>, /role <player> <role>, /trust <player>, /untrust <player|uuid>, /time <hour>, /save, /say <message>, /allowbuild <on|off>");
			case "players", "list" -> {
				if (players.isEmpty()) {
					reply(actor, "No players are online.");
				} else {
					for (ClientConnection c : players.values()) {
						reply(actor, c.username + " - " + c.role.displayName() + " - " + (c.rttMs >= 0 ? c.rttMs + "ms" : "ping ...")
							+ (c.muted ? " - muted" : "") + (c.trusted ? " - trusted" : "") + " - " + c.remoteIp);
					}
				}
			}
			case "say" -> {
				if (args.length == 0) {
					reply(actor, "Usage: /say <message>");
				} else if (actor != null && !actorRole.canMute()) {
					reply(actor, "You do not have permission to use /say.");
				} else {
					String message = String.join(" ", args);
					if (message.length() > Protocol.MAX_CHAT_CHARS) {
						message = message.substring(0, Protocol.MAX_CHAT_CHARS);
					}
					broadcast(new Packet.ChatMessage(SERVER_SENDER, "", "[" + actorName + "] " + message, Packet.ChatMessage.KIND_SYSTEM));
				}
			}
			case "kick" -> commandKick(actor, actorRole, actorName, args);
			case "ban" -> commandBan(actor, actorRole, actorName, args, 0L, false);
			case "tempban" -> commandTempBan(actor, actorRole, actorName, args);
			case "banid" -> commandBanId(actor, actorRole, actorName, args);
			case "unban" -> commandUnban(actor, actorRole, args);
			case "bans" -> {
				if (actor != null && !actorRole.canBan()) {
					reply(actor, "You do not have permission to view bans.");
				} else if (profile.bans().all().isEmpty()) {
					reply(actor, "There are no bans on this server.");
				} else {
					for (BanList.Ban b : profile.bans().all()) {
						reply(actor, b.describe());
					}
				}
			}
			case "mute" -> commandMute(actor, actorRole, actorName, args, true);
			case "unmute" -> commandMute(actor, actorRole, actorName, args, false);
			case "role", "setrole", "op", "deop" -> commandRole(actor, actor, actorRole, actorName, cmd, args);
			case "trust" -> commandTrust(actor, actorRole, actorName, args);
			case "untrust" -> commandUntrust(actor, actorRole, actorName, args);
			case "time" -> commandTime(actor, actorRole, args);
			case "save" -> {
				if (actor != null && !actorRole.canConfigureServer()) {
					reply(actor, "You do not have permission to save the server.");
				} else if (saveWorld("command by " + actorName)) {
					reply(actor, "World saved.");
				} else {
					reply(actor, "World could not be saved (see server log).");
				}
			}
			case "allowbuild" -> {
				if (actor != null && !actorRole.canConfigureServer()) {
					reply(actor, "You do not have permission to change build settings.");
				} else if (args.length != 1 || !(args[0].equalsIgnoreCase("on") || args[0].equalsIgnoreCase("off"))) {
					reply(actor, "Usage: /allowbuild <on|off>");
				} else {
					boolean allow = args[0].equalsIgnoreCase("on");
					config().allowBuild(allow);
					try {
						profile.saveConfig();
					} catch (IOException e) {
						log.error("Could not save server.properties: " + e.getMessage());
					}
					systemMessage("Building is now " + (allow ? "enabled" : "disabled") + " on this server.");
					log.info(actorName + " set allowBuild=" + allow);
				}
			}
			case "stop" -> {
				if (actor != null) {
					reply(actor, "Only the server console can stop the server.");
				} else {
					log.info("Console requested server stop");
					stopRequested = true;
				}
			}
			default -> reply(actor, "Unknown command '/" + cmd + "'. Try /help.");
		}
	}

	private ClientConnection resolveTarget(ClientConnection actor, ServerRole actorRole, String name, boolean needOutrank) {
		ClientConnection target = findPlayer(name);
		if (target == null) {
			reply(actor, "Player '" + name + "' is not online.");
			return null;
		}
		if (actor != null) {
			if (!actor.role.outranks(target.role)) {
				reply(actor, "You cannot moderate a player with an equal or higher role.");
				return null;
			}
			if (target == actor) {
				reply(actor, "You cannot use that command on yourself.");
				return null;
			}
		}
		return target;
	}

	private String reasonFrom(String[] args, int from) {
		if (args.length <= from) {
			return "";
		}
		StringBuilder sb = new StringBuilder();
		for (int i = from; i < args.length; i++) {
			if (sb.length() > 0) {
				sb.append(' ');
			}
			sb.append(args[i]);
		}
		String r = sb.toString().trim();
		return r.length() > 120 ? r.substring(0, 120) : r;
	}

	private void commandKick(ClientConnection actor, ServerRole actorRole, String actorName, String[] args) {
		if (actor != null && !actorRole.canKick()) {
			reply(actor, "You do not have permission to kick players.");
			return;
		}
		if (args.length == 0) {
			reply(actor, "Usage: /kick <player> [reason]");
			return;
		}
		ClientConnection target = resolveTarget(actor, actorRole, args[0], true);
		if (target == null) {
			return;
		}
		String reason = reasonFrom(args, 1);
		if (reason.isEmpty()) {
			reason = "Kicked by " + actorName;
		}
		target.closedByServer = true;
		target.send(new Packet.Kicked(reason));
		dropPlayer(target, "Kicked: " + reason, target.username + " was kicked by " + actorName + " (" + reason + ")");
		log.info(actorName + " kicked " + target.username + ": " + reason);
	}

	private void commandBan(ClientConnection actor, ServerRole actorRole, String actorName, String[] args, long durationMs, boolean temp) {
		if (actor != null && !actorRole.canBan()) {
			reply(actor, "You do not have permission to ban players.");
			return;
		}
		if (args.length == 0) {
			reply(actor, "Usage: /ban <player> [reason]");
			return;
		}
		ClientConnection target = resolveTarget(actor, actorRole, args[0], true);
		if (target == null) {
			return;
		}
		String reason = reasonFrom(args, 1);
		if (reason.isEmpty()) {
			reason = "Banned by " + actorName;
		}
		try {
			BanList.Ban ban = profile.bans().add(target.playerId, target.username, reason, durationMs, actorName);
			target.closedByServer = true;
			target.send(new Packet.Kicked((ban.permanent() ? "Banned: " : "Temporarily banned: ") + reason));
			dropPlayer(target, "Banned: " + reason, target.username + " was banned by " + actorName + " (" + reason + ")");
			log.info(actorName + " banned " + target.username + " (" + target.playerId + "): " + reason);
		} catch (IOException e) {
			reply(actor, "Could not save the ban list: " + e.getMessage());
		}
	}

	private void commandTempBan(ClientConnection actor, ServerRole actorRole, String actorName, String[] args) {
		if (actor != null && !actorRole.canBan()) {
			reply(actor, "You do not have permission to ban players.");
			return;
		}
		if (args.length < 2) {
			reply(actor, "Usage: /tempban <player> <minutes> [reason]");
			return;
		}
		long minutes;
		try {
			minutes = Long.parseLong(args[1]);
		} catch (NumberFormatException e) {
			reply(actor, "Minutes must be a whole number.");
			return;
		}
		if (minutes < 1 || minutes > 525_600) {
			reply(actor, "Minutes must be between 1 and 525600 (one year).");
			return;
		}
		ClientConnection target = resolveTarget(actor, actorRole, args[0], true);
		if (target == null) {
			return;
		}
		String reason = reasonFrom(args, 2);
		if (reason.isEmpty()) {
			reason = "Banned by " + actorName;
		}
		try {
			profile.bans().add(target.playerId, target.username, reason, minutes * 60_000L, actorName);
			target.closedByServer = true;
			target.send(new Packet.Kicked("Temporarily banned for " + minutes + " minutes: " + reason));
			dropPlayer(target, "Banned: " + reason, target.username + " was temporarily banned by " + actorName + " (" + minutes + " min)");
			log.info(actorName + " temporarily banned " + target.username + " for " + minutes + " minutes: " + reason);
		} catch (IOException e) {
			reply(actor, "Could not save the ban list: " + e.getMessage());
		}
	}

	private void commandBanId(ClientConnection actor, ServerRole actorRole, String actorName, String[] args) {
		if (actor != null && !actorRole.canBan()) {
			reply(actor, "You do not have permission to ban players.");
			return;
		}
		if (args.length == 0) {
			reply(actor, "Usage: /banid <player-uuid> [reason]");
			return;
		}
		UUID id;
		try {
			id = UUID.fromString(args[0]);
		} catch (IllegalArgumentException e) {
			reply(actor, "That is not a valid Player ID (UUID).");
			return;
		}
		String name = "";
		ClientConnection online = players.get(id);
		if (online != null) {
			if (actor != null && !actor.role.outranks(online.role)) {
				reply(actor, "You cannot ban a player with an equal or higher role.");
				return;
			}
			name = online.username;
		}
		String reason = reasonFrom(args, 1);
		if (reason.isEmpty()) {
			reason = "Banned by " + actorName;
		}
		try {
			profile.bans().add(id, name, reason, 0L, actorName);
			if (online != null) {
				online.closedByServer = true;
				online.send(new Packet.Kicked("Banned: " + reason));
				dropPlayer(online, "Banned: " + reason, online.username + " was banned by " + actorName + " (" + reason + ")");
			}
			reply(actor, "Banned Player ID " + id + " permanently: " + reason);
			log.info(actorName + " banned Player ID " + id + ": " + reason);
		} catch (IOException e) {
			reply(actor, "Could not save the ban list: " + e.getMessage());
		}
	}

	private void commandUnban(ClientConnection actor, ServerRole actorRole, String[] args) {
		if (actor != null && !actorRole.canBan()) {
			reply(actor, "You do not have permission to unban players.");
			return;
		}
		if (args.length == 0) {
			reply(actor, "Usage: /unban <player-uuid>");
			return;
		}
		UUID id;
		try {
			id = UUID.fromString(args[0]);
		} catch (IllegalArgumentException e) {
			reply(actor, "That is not a valid Player ID (UUID).");
			return;
		}
		try {
			boolean removed = profile.bans().remove(id);
			reply(actor, removed ? "Unbanned Player ID " + id + "." : "No ban exists for " + id + ".");
			if (removed) {
				log.info((actor == null ? "Console" : actor.username) + " unbanned " + id);
			}
		} catch (IOException e) {
			reply(actor, "Could not save the ban list: " + e.getMessage());
		}
	}

	private void commandMute(ClientConnection actor, ServerRole actorRole, String actorName, String[] args, boolean mute) {
		if (actor != null && !actorRole.canMute()) {
			reply(actor, "You do not have permission to mute players.");
			return;
		}
		if (args.length == 0) {
			reply(actor, "Usage: /" + (mute ? "mute" : "unmute") + " <player>");
			return;
		}
		ClientConnection target = resolveTarget(actor, actorRole, args[0], true);
		if (target == null) {
			return;
		}
		target.muted = mute;
		reply(actor, target.username + (mute ? " is now muted." : " is no longer muted."));
		target.send(new Packet.ChatMessage(SERVER_SENDER, "",
			mute ? "You have been muted by " + actorName + "." : "You have been unmuted by " + actorName + ".",
			Packet.ChatMessage.KIND_MODERATION));
		log.info(actorName + (mute ? " muted " : " unmuted ") + target.username);
	}

	private void commandRole(ClientConnection actor, ClientConnection self, ServerRole actorRole, String actorName, String cmd, String[] args) {
		ServerRole newRole;
		String targetName;
		if (cmd.equals("deop")) {
			if (args.length == 0) {
				reply(actor, "Usage: /deop <player>");
				return;
			}
			targetName = args[0];
			newRole = ServerRole.PLAYER;
		} else if (cmd.equals("op")) {
			if (args.length == 0) {
				reply(actor, "Usage: /op <player>");
				return;
			}
			targetName = args[0];
			newRole = ServerRole.ADMINISTRATOR;
		} else {
			if (args.length < 2) {
				reply(actor, "Usage: /role <player> <owner|administrator|moderator|player|guest>");
				return;
			}
			targetName = args[0];
			newRole = parseRole(args[1]);
			if (newRole == null) {
				reply(actor, "Unknown role '" + args[1] + "'. Use owner, administrator, moderator, player or guest.");
				return;
			}
		}
		if (newRole == ServerRole.OWNER) {
			reply(actor, "The Owner role belongs to the server console and cannot be granted.");
			return;
		}
		if (actor != null && !actorRole.canChangeRoles()) {
			reply(actor, "You do not have permission to change roles.");
			return;
		}
		ClientConnection target = findPlayer(targetName);
		if (target == null) {
			reply(actor, "Player '" + targetName + "' is not online.");
			return;
		}
		if (actor != null) {
			if (target == actor) {
				reply(actor, "You cannot change your own role.");
				return;
			}
			if (!ServerRole.canAssign(actor.role, target.role, newRole)) {
				reply(actor, "You cannot assign " + newRole.displayName() + " to " + target.username + ".");
				return;
			}
		}
		target.role = newRole;
		broadcast(new Packet.RoleChanged(target.playerId, newRole));
		systemMessage(actorName + " set " + target.username + "'s role to " + newRole.displayName() + ".");
		log.info(actorName + " set role of " + target.username + " to " + newRole);
	}

	private static ServerRole parseRole(String text) {
		String t = text.trim().toUpperCase(Locale.ROOT);
		return switch (t) {
			case "OWNER" -> ServerRole.OWNER;
			case "ADMINISTRATOR", "ADMIN" -> ServerRole.ADMINISTRATOR;
			case "MODERATOR", "MOD" -> ServerRole.MODERATOR;
			case "PLAYER" -> ServerRole.PLAYER;
			case "GUEST" -> ServerRole.GUEST;
			default -> null;
		};
	}

	private void commandTrust(ClientConnection actor, ServerRole actorRole, String actorName, String[] args) {
		if (actor != null && !actorRole.canChangeRoles()) {
			reply(actor, "You do not have permission to trust players.");
			return;
		}
		if (args.length == 0) {
			reply(actor, "Usage: /trust <player>");
			return;
		}
		ClientConnection target = resolveTarget(actor, actorRole, args[0], true);
		if (target == null) {
			return;
		}
		try {
			profile.trusted().add(target.playerId, target.username, actorName);
			String token = IdentityCredential.issue(profile.secrets().keyPair(), target.playerId, target.username,
				Instant.now(), Duration.ofDays(30));
			target.trusted = true;
			target.send(new Packet.Credential(token));
			broadcast(new Packet.PlayerTrusted(target.playerId, true));
			systemMessage(actorName + " marked " + target.username + " as a trusted player and issued a signed credential.");
			log.info(actorName + " trusted " + target.username + " (" + target.playerId + ")");
		} catch (IOException e) {
			reply(actor, "Could not save the trusted list: " + e.getMessage());
		}
	}

	private void commandUntrust(ClientConnection actor, ServerRole actorRole, String actorName, String[] args) {
		if (actor != null && !actorRole.canChangeRoles()) {
			reply(actor, "You do not have permission to revoke trust.");
			return;
		}
		if (args.length == 0) {
			reply(actor, "Usage: /untrust <player|player-uuid>");
			return;
		}
		UUID id = null;
		ClientConnection online = findPlayer(args[0]);
		if (online != null) {
			if (actor != null && !actor.role.outranks(online.role)) {
				reply(actor, "You cannot revoke trust for a player with an equal or higher role.");
				return;
			}
			id = online.playerId;
		} else {
			try {
				id = UUID.fromString(args[0]);
			} catch (IllegalArgumentException e) {
				reply(actor, "Player '" + args[0] + "' is not online and is not a Player ID.");
				return;
			}
		}
		try {
			boolean removed = profile.trusted().remove(id);
			if (online != null) {
				online.trusted = false;
				broadcast(new Packet.PlayerTrusted(id, false));
			}
			reply(actor, removed ? "Revoked trust for Player ID " + id + "." : "That Player ID was not on the trusted list.");
			if (removed) {
				log.info(actorName + " revoked trust for " + id);
			}
		} catch (IOException e) {
			reply(actor, "Could not save the trusted list: " + e.getMessage());
		}
	}

	private void commandTime(ClientConnection actor, ServerRole actorRole, String[] args) {
		if (actor != null && !actorRole.canConfigureServer()) {
			reply(actor, "You do not have permission to change the time of day.");
			return;
		}
		if (args.length != 1) {
			reply(actor, "Usage: /time <hour 0-24>");
			return;
		}
		float hour;
		try {
			hour = Float.parseFloat(args[0]);
		} catch (NumberFormatException e) {
			reply(actor, "Hour must be a number between 0 and 24.");
			return;
		}
		if (!Float.isFinite(hour) || hour < 0f || hour > 24f) {
			reply(actor, "Hour must be between 0 and 24.");
			return;
		}
		world.timeOfDay(hour);
		JsonObject state = new JsonObject();
		state.addProperty("timeOfDay", world.timeOfDay());
		broadcast(new Packet.GameState(state.toString()));
		systemMessage("Time of day set to " + String.format(Locale.ROOT, "%.1f", world.timeOfDay()) + ":00.");
	}

	private static float clamp(float v, float min, float max) {
		if (!Float.isFinite(v)) {
			return 0f;
		}
		return Math.max(min, Math.min(max, v));
	}
}
