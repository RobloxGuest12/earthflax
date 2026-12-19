package com.earthflax.server.hoster;

import com.earthflax.common.paths.EarthflaxPaths;
import com.earthflax.common.protocol.Protocol;
import com.earthflax.common.server.ServerConfig;
import com.earthflax.common.world.WorldIO;
import com.earthflax.networking.ServerStatus;
import com.earthflax.server.DedicatedServer;
import com.earthflax.server.ServerLog;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server Hoster backend: manages any number of dedicated server profiles
 * (create, configure, delete, start, stop, restart), tracks their logs and
 * reports status for the hoster UI. Nothing here opens firewall ports; the
 * server simply binds the port configured by the user.
 */
public final class ServerManager {

	private final EarthflaxPaths paths;
	private final Map<String, DedicatedServer> running = new ConcurrentHashMap<>();
	private final Map<String, ServerLog> logs = new ConcurrentHashMap<>();

	public ServerManager(EarthflaxPaths paths) {
		this.paths = paths;
	}

	public EarthflaxPaths paths() {
		return paths;
	}

	/** All profiles on disk, sorted by id. Corrupt or unrelated directories are skipped. */
	public List<ServerProfile> profiles() {
		List<ServerProfile> result = new ArrayList<>();
		Path root = paths.serverConfigDir();
		if (!Files.isDirectory(root)) {
			return result;
		}
		try (var stream = Files.list(root)) {
			stream.filter(Files::isDirectory).forEach(dir -> {
				if (Files.isRegularFile(dir.resolve(ServerConfig.FILE_NAME))) {
					try {
						result.add(ServerProfile.load(dir));
					} catch (IOException | RuntimeException ignored) {
						// Unreadable profile: skip it rather than breaking the whole hoster.
					}
				}
			});
		} catch (IOException ignored) {
			// return what we have
		}
		result.sort(Comparator.comparing(ServerProfile::id));
		return result;
	}

	/** Loads one profile by id, or null when it does not exist. */
	public ServerProfile profile(String id) {
		if (!ServerProfiles.isValidId(id)) {
			return null;
		}
		Path dir = paths.serverProfileDir(id);
		if (!Files.isRegularFile(dir.resolve(ServerConfig.FILE_NAME))) {
			return null;
		}
		try {
			return ServerProfile.load(dir);
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/**
	 * Creates a new profile. The folder id is derived from {@code name} and made
	 * unique; the default port is the first free port from 27015 upward that is
	 * not already used by another profile.
	 */
	public ServerProfile create(String name) throws IOException {
		paths.ensureDirectories();
		String display = name == null || name.isBlank() ? "My Server" : name.trim();
		String base = ServerProfiles.slugify(display);
		String id = base;
		int n = 2;
		while (Files.exists(paths.serverProfileDir(id))) {
			id = base + "-" + n++;
		}
		ServerConfig config = ServerConfig.defaults();
		config.name(display.length() > 48 ? display.substring(0, 48) : display);
		config.port(nextFreePort());
		config.world("baseplate");
		return ServerProfile.create(paths.serverProfileDir(id), config);
	}

	/** Finds a port not referenced by any existing profile (default 27015..27115). */
	public int nextFreePort() {
		boolean[] used = new boolean[1024];
		for (ServerProfile p : profiles()) {
			int port = p.config().port();
			if (port >= 27015 && port < 27015 + used.length) {
				used[port - 27015] = true;
			}
		}
		for (int i = 0; i < used.length; i++) {
			if (!used[i]) {
				return 27015 + i;
			}
		}
		return 27015;
	}

	/** Stops (if running) and deletes the profile directory. */
	public boolean delete(String id) {
		if (!ServerProfiles.isValidId(id)) {
			return false;
		}
		stop(id);
		Path dir = paths.serverProfileDir(id);
		if (!Files.isDirectory(dir)) {
			return false;
		}
		ServerLog log = logs.remove(id);
		if (log != null) {
			log.close();
		}
		try {
			deleteRecursively(dir);
			Path logFile = logFile(id);
			if (logFile != null) {
				Files.deleteIfExists(logFile);
			}
			return true;
		} catch (IOException e) {
			return false;
		}
	}

	private static void deleteRecursively(Path dir) throws IOException {
		Files.walkFileTree(dir, new SimpleFileVisitor<>() {
			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
				Files.deleteIfExists(file);
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult postVisitDirectory(Path d, IOException exc) throws IOException {
				Files.deleteIfExists(d);
				return FileVisitResult.CONTINUE;
			}
		});
	}

	// ------------------------------------------------------------------
	// World selection
	// ------------------------------------------------------------------

	/**
	 * Selects which world the server uses. Templates ({@code baseplate},
	 * {@code starter}, {@code obby}, {@code showcase}) are created on first
	 * start. Any other world is copied from the user's worlds folder into the
	 * server's own folder so the server never writes into the user's copy.
	 */
	public void selectWorld(String id, String worldReference) throws IOException {
		ServerProfile p = require(id);
		String reference = worldReference == null ? "" : worldReference.trim();
		if (reference.isEmpty()) {
			throw new IOException("world name is required");
		}
		String templateName = reference.toLowerCase(Locale.ROOT);
		if (templateName.endsWith(".efworld")) {
			templateName = templateName.substring(0, templateName.length() - ".efworld".length());
		}
		if (com.earthflax.common.world.WorldTemplates.ALL.contains(templateName) && !Files.isRegularFile(paths.worldsDir().resolve(reference))) {
			boolean wasRunning = isRunning(id);
			if (wasRunning) {
				stop(id);
			}
			Files.deleteIfExists(p.worldFile());
			p.config().world(templateName);
			p.saveConfig();
			if (wasRunning) {
				start(id);
			}
			return;
		}
		Path source = paths.resolveWorld(reference);
		if (!Files.isRegularFile(source)) {
			throw new IOException("world not found: " + reference);
		}
		// Validate before touching the profile: refuse corrupt world files.
		WorldIO.load(source);
		boolean wasRunning = isRunning(id);
		if (wasRunning) {
			stop(id);
		}
		String fileName = source.getFileName().toString();
		if (fileName.toLowerCase(Locale.ROOT).endsWith(".efworld")) {
			fileName = fileName.substring(0, fileName.length() - ".efworld".length());
		}
		String safe = fileName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_\\-]", "_");
		if (safe.isEmpty()) {
			safe = "custom";
		}
		Files.createDirectories(p.worldsDir());
		Files.copy(source, p.worldsDir().resolve(safe + ".efworld"), StandardCopyOption.REPLACE_EXISTING);
		p.config().world(safe);
		p.saveConfig();
		if (wasRunning) {
			start(id);
		}
	}

	// ------------------------------------------------------------------
	// Start / stop / logs
	// ------------------------------------------------------------------

	public boolean isRunning(String id) {
		DedicatedServer server = running.get(id);
		return server != null && server.isRunning();
	}

	/** The live server instance for a profile, or null when it is stopped. */
	public DedicatedServer server(String id) {
		DedicatedServer s = running.get(id);
		return s != null && s.isRunning() ? s : null;
	}

	/** Starts a profile. Throws IOException when the port cannot be bound or the world is unreadable. */
	public DedicatedServer start(String id) throws IOException {
		ServerProfile profile = require(id);
		synchronized (this) {
			DedicatedServer existing = running.get(id);
			if (existing != null && existing.isRunning()) {
				return existing;
			}
			ServerLog log = logFor(id);
			DedicatedServer server = new DedicatedServer(profile, log);
			server.start();
			running.put(id, server);
			return server;
		}
	}

	/** Stops a profile if it is running. Blocks until the world has been saved. */
	public void stop(String id) {
		DedicatedServer server;
		synchronized (this) {
			server = running.remove(id);
		}
		if (server != null) {
			server.stop();
		}
	}

	public void restart(String id) throws IOException {
		stop(id);
		start(id);
	}

	/** Stops every running server (used when the hoster exits). */
	public void stopAll() {
		for (String id : new ArrayList<>(running.keySet())) {
			stop(id);
		}
	}

	/** Online players of a running server (empty list when the server is stopped). */
	public List<DedicatedServer.OnlinePlayer> onlinePlayers(String id) {
		DedicatedServer server = server(id);
		return server == null ? List.of() : server.onlinePlayers();
	}

	/** Sends a console command to the running server (queued for its tick thread). */
	public boolean command(String id, String line) {
		DedicatedServer server = server(id);
		if (server == null) {
			return false;
		}
		server.handleConsoleCommand(line);
		return true;
	}

	/** Log sink for a profile; the same instance is reused for the lifetime of this manager. */
	public ServerLog logFor(String id) {
		return logs.computeIfAbsent(id, key -> new ServerLog(logFile(key), null));
	}

	private Path logFile(String id) {
		if (!ServerProfiles.isValidId(id)) {
			return null;
		}
		return paths.serverLogsDir().resolve(id + ".log");
	}

	/** Recent log lines for the hoster log viewer (live ring buffer when running, else the file). */
	public List<String> recentLogs(String id, int maxLines) {
		DedicatedServer server = server(id);
		ServerLog log = server != null ? server.log() : logs.get(id);
		if (log != null) {
			List<String> lines = log.recent(maxLines);
			if (!lines.isEmpty() || server != null) {
				return lines;
			}
		}
		Path file = logFile(id);
		if (file == null) {
			return List.of();
		}
		try {
			return ServerLog.tailFile(file, maxLines);
		} catch (IOException e) {
			return List.of();
		}
	}

	/** Status for the hoster list: online servers report live values, stopped ones are marked offline. */
	public ServerStatus status(String id) {
		ServerProfile p = profile(id);
		if (p == null) {
			return null;
		}
		DedicatedServer server = server(id);
		if (server != null) {
			ServerStatus s = server.status();
			return new ServerStatus(p.config().name(), p.config().description(), p.config().motd(), "localhost:" + server.port(),
				s.resolvedAddress(), s.players(), p.config().maxPlayers(), p.config().gameMode(), Protocol.SERVER_SOFTWARE,
				s.worldName(), s.worldSize(), p.config().passwordRequired(), p.config().isWhitelistEnabled(),
				s.uptimeSeconds(), -1, true, "hoster");
		}
		return new ServerStatus(p.config().name(), p.config().description(), p.config().motd(),
			"localhost:" + p.config().port(), "", 0, p.config().maxPlayers(), p.config().gameMode(),
			Protocol.SERVER_SOFTWARE, p.config().world(), 0, p.config().passwordRequired(),
			p.config().isWhitelistEnabled(), 0, -1, false, "hoster");
	}

	/** Closes log files (call after {@link #stopAll()}). */
	public void close() {
		stopAll();
		for (ServerLog log : logs.values()) {
			log.close();
		}
		logs.clear();
	}

	private ServerProfile require(String id) {
		ServerProfile p = profile(id);
		if (p == null) {
			throw new IllegalArgumentException("no server profile with id '" + id + "'");
		}
		return p;
	}
}
