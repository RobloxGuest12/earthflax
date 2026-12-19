package com.earthflax.game;

import com.earthflax.common.identity.AvatarConfig;
import com.earthflax.common.identity.PlayerIdentity;
import com.earthflax.common.networking.ServerAddress;
import com.earthflax.common.paths.EarthflaxPaths;
import com.earthflax.common.physics.PlayerBody;
import com.earthflax.common.physics.PlayerPhysics;
import com.earthflax.common.player.PlayerState;
import com.earthflax.common.player.PlayerSummary;
import com.earthflax.common.player.ServerRole;
import com.earthflax.common.protocol.Packet;
import com.earthflax.common.protocol.Protocol;
import com.earthflax.common.security.CredentialStore;
import com.earthflax.common.world.Brick;
import com.earthflax.common.world.SpawnPoint;
import com.earthflax.common.world.WorldData;
import com.earthflax.common.world.WorldIO;
import com.earthflax.networking.GameClient;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Multiplayer session backed by {@link GameClient}. The server is
 * authoritative: local movement is predicted with the shared physics and
 * reconciled against snapshots, while world edits and chat go through the
 * server.
 */
public final class NetworkSession implements GameSession {

	private record InputSample(int seq, float moveX, float moveZ, boolean jump) {
	}

	private static final double TELEPORT_DISTANCE_SQ = 144.0; // 12 studs
	private static final double RECONCILE_EPSILON_SQ = 0.0009; // 0.03 studs

	private final GameClient client;
	private final EarthflaxPaths paths;
	private final CredentialStore credentials;
	private final Packet.HelloOk hello;
	private final UUID localId;
	private final String localName;
	private final AvatarConfig localAvatar;
	private final PlayerBody body = new PlayerBody();

	private WorldData world;
	private int worldRevision = -1;
	private boolean bodyStarted;
	private boolean hasServerPos;

	private final Map<UUID, PlayerSummary> roster = new LinkedHashMap<>();
	private final Map<UUID, RemotePlayer> remotes = new LinkedHashMap<>();
	private final ArrayDeque<InputSample> pending = new ArrayDeque<>();
	private final List<ChatLine> chat = new ArrayList<>();
	private final ArrayDeque<String> events = new ArrayDeque<>();

	private ServerRole myRole;
	private SpawnPoint respawn;
	private String checkpointName = "";
	private String gameMode;
	private float timeOfDay;
	private int nextSeq = 1;
	private float accumulator;
	private boolean disconnected;
	private String disconnectReason = "";
	private boolean closed;
	private boolean savedWorldOnce;

	private NetworkSession(GameClient client, PlayerIdentity identity, EarthflaxPaths paths, CredentialStore credentials) {
		this.client = client;
		this.paths = paths;
		this.credentials = credentials;
		this.hello = client.hello();
		this.localId = hello.playerId();
		this.localName = identity.username();
		this.localAvatar = identity.avatar() != null ? identity.avatar().copy() : new AvatarConfig();
		this.myRole = hello.role();
		this.gameMode = hello.gameMode();
		this.timeOfDay = WorldData.DEFAULT_TIME_OF_DAY;
		PlayerSummary self = new PlayerSummary(localId, localName, localName, myRole, localAvatar, false);
		roster.put(localId, self);
		respawn = new SpawnPoint(0f, 0f, 0f, 0f);
	}

	/** Connects and completes the handshake. Throws IOException on network errors or rejection. */
	public static NetworkSession connect(ServerAddress address, PlayerIdentity identity, String password,
		EarthflaxPaths paths, int timeoutMs) throws IOException {
		CredentialStore credentials = new CredentialStore(paths.credentialsFile()).load();
		GameClient client = GameClient.connect(address, identity, password, credentials, timeoutMs);
		return new NetworkSession(client, identity, paths, credentials);
	}

	@Override
	public Kind kind() {
		return Kind.MULTIPLAYER;
	}

	@Override
	public WorldData world() {
		return world;
	}

	@Override
	public UUID localPlayerId() {
		return localId;
	}

	@Override
	public String localUsername() {
		return localName;
	}

	@Override
	public AvatarConfig localAvatar() {
		return localAvatar;
	}

	@Override
	public PlayerBody body() {
		return body;
	}

	@Override
	public void look(float yaw, float pitch) {
		if (closed) {
			return;
		}
		body.yaw = SpawnPoint.normalizeYaw(yaw);
		body.pitch = PlayerBody.clampPitch(pitch);
	}

	@Override
	public void step(float frameDt, float moveX, float moveZ, boolean jump) {
		if (closed) {
			return;
		}
		pump();
		float dt = Math.max(0f, Math.min(0.1f, frameDt));
		if (!disconnected && world != null) {
			if (!bodyStarted) {
				SpawnPoint sp = world.spawn();
				body.teleport(sp.x(), sp.y(), sp.z(), sp.yaw(), 0f);
				respawn = sp;
				timeOfDay = world.timeOfDay();
				bodyStarted = true;
			}
			accumulator += dt;
			int steps = 0;
			while (accumulator >= PlayerPhysics.FIXED_DT && steps < 8) {
				accumulator -= PlayerPhysics.FIXED_DT;
				steps++;
				fixedStep(moveX, moveZ, jump);
			}
			if (steps == 8) {
				accumulator = 0f;
			}
		}
		updateRemotes(dt);
	}

	@Override
	public void idle(float frameDt) {
		// Keep sending idle inputs so the server stops applying the last movement.
		step(frameDt, 0f, 0f, false);
	}

	private void fixedStep(float moveX, float moveZ, boolean jump) {
		int seq = nextSeq++;
		client.send(new Packet.Input(seq, moveX, moveZ, jump, body.yaw, body.pitch));
		InputSample sample = new InputSample(seq, moveX, moveZ, jump);
		pending.addLast(sample);
		if (pending.size() > 240) {
			pending.pollFirst();
		}
		boolean wasOnGround = body.onGround;
		float prevVy = body.vy;
		PlayerPhysics.step(world, body, moveX, moveZ, jump, PlayerPhysics.FIXED_DT);
		if (jump && wasOnGround && body.vy > 0f) {
			events.add("jump");
		} else if (!wasOnGround && body.onGround && prevVy < -22f) {
			events.add("land");
		}
	}

	private void updateRemotes(float dt) {
		for (RemotePlayer rp : remotes.values()) {
			rp.update(dt);
		}
	}

	// ------------------------------------------------------------------
	// Incoming packets
	// ------------------------------------------------------------------

	private void pump() {
		if (client == null) {
			return;
		}
		List<Packet> packets = client.drain();
		for (Packet packet : packets) {
			handlePacket(packet);
		}
		if (!disconnected && !client.isConnected()) {
			// Allow a final packet queued before the socket closed to be processed first.
			for (Packet packet : client.drain()) {
				handlePacket(packet);
			}
			disconnected = true;
			disconnectReason = client.closeReason() == null || client.closeReason().isBlank()
				? "Connection lost." : client.closeReason();
			events.add("disconnect");
			addChat("", disconnectReason, Packet.ChatMessage.KIND_SYSTEM);
		}
	}

	private void handlePacket(Packet packet) {
		if (packet instanceof Packet.HelloOk) {
			return;
		}
		if (packet instanceof Packet.WorldDataPacket wd) {
			if (wd.revision() < worldRevision) {
				return;
			}
			try {
				WorldData parsed = WorldIO.fromJson(wd.worldJson());
				world = parsed;
				worldRevision = wd.revision();
				if (!savedWorldOnce) {
					timeOfDay = parsed.timeOfDay();
				}
				events.add("world");
			} catch (IOException | RuntimeException e) {
				addChat("", "Server sent an unreadable world: " + e.getMessage(), Packet.ChatMessage.KIND_SYSTEM);
			}
		} else if (packet instanceof Packet.Snapshot snapshot) {
			handleSnapshot(snapshot);
		} else if (packet instanceof Packet.PlayerList list) {
			applyPlayerList(list.players());
		} else if (packet instanceof Packet.PlayerJoin join) {
			PlayerSummary s = join.player();
			if (s != null && !s.playerId().equals(localId)) {
				roster.put(s.playerId(), s);
				RemotePlayer rp = remotes.get(s.playerId());
				if (rp == null) {
					remotes.put(s.playerId(), new RemotePlayer(s));
				} else {
					rp.setSummary(s);
				}
			}
		} else if (packet instanceof Packet.PlayerLeave leave) {
			roster.remove(leave.playerId());
			remotes.remove(leave.playerId());
		} else if (packet instanceof Packet.RoleChanged change) {
			updateSummary(change.playerId(), s -> s.withRole(change.role()));
			if (change.playerId().equals(localId)) {
				myRole = change.role();
			}
		} else if (packet instanceof Packet.PlayerTrusted trusted) {
			updateSummary(trusted.playerId(), s -> s.withTrusted(trusted.trusted()));
		} else if (packet instanceof Packet.ChatMessage msg) {
			addChat(msg.username(), msg.text(), msg.kind());
			if (msg.kind() == Packet.ChatMessage.KIND_PLAYER) {
				events.add("chat");
			}
		} else if (packet instanceof Packet.BrickAdded added) {
			if (world != null && added.brick() != null) {
				try {
					world.addBrick(added.brick());
				} catch (IllegalArgumentException ignored) {
					// A stale or duplicate brick must not break the session.
				}
				worldRevision = Math.max(worldRevision, added.revision());
				events.add("place");
			}
		} else if (packet instanceof Packet.BrickUpdated updated) {
			if (world != null && updated.brick() != null) {
				try {
					world.updateBrick(updated.brick());
				} catch (IllegalArgumentException ignored) {
					// Brick was removed or changed in the meantime.
				}
				worldRevision = Math.max(worldRevision, updated.revision());
				events.add("place");
			}
		} else if (packet instanceof Packet.BrickRemoved removed) {
			if (world != null && world.removeBrick(removed.brickId()) != null) {
				worldRevision = Math.max(worldRevision, removed.revision());
				events.add("delete");
			}
		} else if (packet instanceof Packet.GameState gs) {
			applyGameState(gs.json());
		} else if (packet instanceof Packet.Credential credential) {
			try {
				credentials.put(hello.serverFingerprint(), credential.token(), hello.serverName());
				credentials.save();
				addChat("", "Saved a trusted-player credential for this server.", Packet.ChatMessage.KIND_SYSTEM);
			} catch (IOException | RuntimeException e) {
				addChat("", "Could not save server credential: " + e.getMessage(), Packet.ChatMessage.KIND_SYSTEM);
			}
		} else if (packet instanceof Packet.Error error) {
			addChat("", error.message(), Packet.ChatMessage.KIND_MODERATION);
			events.add("error");
		} else if (packet instanceof Packet.WorldSaved saved) {
			addChat("", "World saved on the server (" + saved.bricks() + " bricks).", Packet.ChatMessage.KIND_SYSTEM);
			events.add("saved");
		} else if (packet instanceof Packet.Kicked kick) {
			disconnected = true;
			disconnectReason = "Kicked: " + kick.reason();
			events.add("disconnect");
			addChat("", disconnectReason, Packet.ChatMessage.KIND_MODERATION);
		} else if (packet instanceof Packet.Disconnect disconnect) {
			// The server is shutting down or closing the session deliberately.
			disconnected = true;
			disconnectReason = disconnect.reason() == null || disconnect.reason().isBlank()
				? "Server closed the connection." : disconnect.reason();
			events.add("disconnect");
			addChat("", "Disconnected: " + disconnectReason, Packet.ChatMessage.KIND_SYSTEM);
		}
	}

	private void updateSummary(UUID id, java.util.function.UnaryOperator<PlayerSummary> change) {
		PlayerSummary current = roster.get(id);
		if (current != null) {
			roster.put(id, change.apply(current));
		}
		RemotePlayer rp = remotes.get(id);
		if (rp != null) {
			PlayerSummary updated = roster.get(id);
			if (updated != null) {
				rp.setSummary(updated);
			}
		}
	}

	private void applyPlayerList(List<PlayerSummary> list) {
		roster.clear();
		for (PlayerSummary s : list) {
			roster.put(s.playerId(), s);
			if (s.playerId().equals(localId)) {
				myRole = s.role();
			}
		}
		PlayerSummary self = roster.get(localId);
		if (self == null) {
			roster.put(localId, new PlayerSummary(localId, localName, localName, myRole, localAvatar, false));
		}
		// Keep remote state for players still present, drop the rest, add newcomers.
		for (PlayerSummary s : list) {
			if (s.playerId().equals(localId)) {
				continue;
			}
			RemotePlayer rp = remotes.get(s.playerId());
			if (rp == null) {
				remotes.put(s.playerId(), new RemotePlayer(s));
			} else {
				rp.setSummary(s);
			}
		}
		remotes.keySet().removeIf(id -> !roster.containsKey(id));
	}

	private void applyGameState(String json) {
		try {
			JsonObject root = JsonParser.parseString(json).getAsJsonObject();
			if (root.has("gameMode") && root.get("gameMode").isJsonPrimitive()) {
				gameMode = root.get("gameMode").getAsString();
			}
			if (root.has("checkpoint") && root.get("checkpoint").isJsonPrimitive()) {
				checkpointName = root.get("checkpoint").getAsString();
			}
			if (root.has("timeOfDay") && root.get("timeOfDay").isJsonPrimitive()) {
				timeOfDay = root.get("timeOfDay").getAsFloat();
				savedWorldOnce = true;
			}
			if (root.has("respawn") && root.get("respawn").isJsonObject()) {
				JsonObject r = root.getAsJsonObject("respawn");
				if (r.has("x") && r.has("y") && r.has("z")) {
					float yaw = r.has("yaw") ? r.get("yaw").getAsFloat() : 0f;
					SpawnPoint sp = new SpawnPoint(r.get("x").getAsFloat(), r.get("y").getAsFloat(), r.get("z").getAsFloat(), yaw);
					if (Float.isFinite(sp.x()) && Float.isFinite(sp.y()) && Float.isFinite(sp.z())) {
						respawn = sp;
					}
				}
			}
		} catch (RuntimeException e) {
			// Malformed game state from the server is ignored rather than crashing the client.
		}
	}

	private void handleSnapshot(Packet.Snapshot snapshot) {
		java.util.Set<UUID> seen = new java.util.HashSet<>();
		for (PlayerState state : snapshot.players()) {
			seen.add(state.playerId());
			if (state.playerId().equals(localId)) {
				reconcile(snapshot.ackSeq(), state);
			} else {
				RemotePlayer rp = remotes.get(state.playerId());
				if (rp == null) {
					PlayerSummary summary = roster.get(state.playerId());
					if (summary == null) {
						continue;
					}
					rp = new RemotePlayer(summary);
					remotes.put(state.playerId(), rp);
				}
				rp.applyState(state);
			}
		}
	}

	private void reconcile(int ackSeq, PlayerState serverState) {
		while (!pending.isEmpty() && pending.peekFirst().seq <= ackSeq) {
			pending.pollFirst();
		}
		if (world == null) {
			return;
		}
		double ex = body.x - serverState.x();
		double ey = body.y - serverState.y();
		double ez = body.z - serverState.z();
		double errSq = ex * ex + ey * ey + ez * ez;
		boolean onGround = (serverState.flags() & PlayerState.FLAG_ON_GROUND) != 0;
		if (!hasServerPos || errSq > TELEPORT_DISTANCE_SQ) {
			// First snapshot or a server-side teleport (respawn, checkpoint): accept it.
			float yaw = body.yaw;
			float pitch = body.pitch;
			body.x = serverState.x();
			body.y = serverState.y();
			body.z = serverState.z();
			body.vx = 0f;
			body.vy = 0f;
			body.vz = 0f;
			body.onGround = onGround;
			body.yaw = yaw;
			body.pitch = pitch;
			pending.clear();
			hasServerPos = true;
			return;
		}
		if (errSq > RECONCILE_EPSILON_SQ) {
			// Rewind to the authoritative state and replay inputs the server has not processed yet.
			body.x = serverState.x();
			body.y = serverState.y();
			body.z = serverState.z();
			body.vx = 0f;
			body.vy = 0f;
			body.vz = 0f;
			body.onGround = onGround;
			for (InputSample s : pending) {
				PlayerPhysics.step(world, body, s.moveX, s.moveZ, s.jump, PlayerPhysics.FIXED_DT);
			}
		} else if (onGround) {
			// Keep grounded state in sync (e.g. standing on a brick someone just placed).
			body.onGround = true;
		}
	}

	private void addChat(String sender, String text, int kind) {
		String s = sender == null ? "" : sender;
		String t = text == null ? "" : text;
		long now = System.currentTimeMillis();
		if (kind == Packet.ChatMessage.KIND_PLAYER) {
			// The server also broadcasts a plain system echo of player chat; collapse the duplicate.
			if (!chat.isEmpty()) {
				ChatLine last = chat.get(chat.size() - 1);
				if (last.kind() == Packet.ChatMessage.KIND_SYSTEM && last.text().equals(s + ": " + t)) {
					chat.remove(chat.size() - 1);
				}
			}
		}
		if (kind == Packet.ChatMessage.KIND_SYSTEM && !chat.isEmpty()) {
			ChatLine last = chat.get(chat.size() - 1);
			if (last.kind() == Packet.ChatMessage.KIND_PLAYER && (s + ": " + t).equals(last.sender() + ": " + last.text())) {
				return;
			}
		}
		chat.add(new ChatLine(s, t, kind, now));
		if (chat.size() > 300) {
			chat.subList(0, chat.size() - 300).clear();
		}
	}

	// ------------------------------------------------------------------
	// Outgoing actions
	// ------------------------------------------------------------------

	@Override
	public void requestRespawn() {
		client.send(new Packet.Respawn());
	}

	@Override
	public void sendChat(String raw) {
		String text = raw == null ? "" : raw.trim();
		if (text.isEmpty()) {
			return;
		}
		if (text.length() > Protocol.MAX_CHAT_CHARS) {
			text = text.substring(0, Protocol.MAX_CHAT_CHARS);
		}
		client.send(new Packet.Chat(text));
	}

	@Override
	public boolean canBuild() {
		return !disconnected && myRole.canBuild();
	}

	@Override
	public boolean placeBrick(Brick draft) {
		if (disconnected || draft == null) {
			return false;
		}
		return client.send(new Packet.PlaceBrick(draft.withId(0)));
	}

	@Override
	public boolean updateBrick(Brick brick) {
		if (disconnected || brick == null) {
			return false;
		}
		return client.send(new Packet.UpdateBrick(brick));
	}

	@Override
	public boolean deleteBrick(int id) {
		if (disconnected) {
			return false;
		}
		return client.send(new Packet.DeleteBrick(id));
	}

	@Override
	public List<PlayerSummary> players() {
		return new ArrayList<>(roster.values());
	}

	@Override
	public Collection<RemotePlayer> remotePlayers() {
		return remotes.values();
	}

	@Override
	public List<ChatLine> chat() {
		return chat;
	}

	@Override
	public List<String> drainEvents() {
		List<String> out = new ArrayList<>(events);
		events.clear();
		return out;
	}

	@Override
	public Status status() {
		int ping = (int) client.rttMs();
		long connectedSeconds = Math.max(0L, (System.currentTimeMillis() - client.connectedAtMs()) / 1000L);
		return new Status(Kind.MULTIPLAYER, hello.serverName(), hello.motd(), hello.worldName(), gameMode,
			myRole.displayName(), ping, !disconnected && client.isConnected(),
			disconnected ? disconnectReason : "", client.wasKicked(), canBuild(), checkpointName, connectedSeconds);
	}

	@Override
	public GameStateInfo gameState() {
		return new GameStateInfo(gameMode, respawn, checkpointName);
	}

	@Override
	public float worldTime() {
		return timeOfDay;
	}

	@Override
	public void saveNow() {
		// The server owns persistence; nothing to write on disk.
	}

	@Override
	public void close() {
		if (closed) {
			return;
		}
		closed = true;
		client.close();
	}

	public ServerAddress address() {
		return client.address();
	}
}
