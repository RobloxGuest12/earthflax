package com.earthflax.server;

import com.earthflax.common.paths.EarthflaxPaths;
import com.earthflax.common.server.ServerConfig;
import com.earthflax.server.hoster.ServerManager;
import com.earthflax.server.hoster.ServerProfile;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.function.Consumer;

/**
 * Standalone dedicated server entry point.
 *
 * <pre>
 * java ... com.earthflax.server.ServerMain --profile &lt;id&gt; [--data-dir &lt;dir&gt;]
 * java ... com.earthflax.server.ServerMain --dir &lt;profile-dir&gt; [--port N] [--name ...] ...
 * </pre>
 *
 * Console commands are typed on standard input (see {@code /help} in game).
 * When standard input closes the server keeps running until it is stopped by
 * a shutdown signal, so it can safely be run as a background service.
 */
public final class ServerMain {

	private ServerMain() {
	}

	public static void main(String[] args) {
		int exitCode = run(args, System.out::println);
		if (exitCode != 0) {
			System.exit(exitCode);
		}
	}

	/** Runs the server and blocks until it stops. Returns a process exit code. */
	public static int run(String[] args, Consumer<String> out) {
		String profileId = null;
		String dir = null;
		String dataDir = System.getProperty(EarthflaxPaths.DATA_DIR_PROPERTY);
		String overrideName = null;
		Integer overridePort = null;
		Integer overrideMax = null;
		String overrideWorld = null;
		String overridePassword = null;
		Integer overrideAutoSave = null;

		for (int i = 0; i < args.length; i++) {
			String a = args[i];
			String next = i + 1 < args.length ? args[i + 1] : null;
			try {
				switch (a) {
					case "--profile" -> {
						profileId = require(next, a);
						i++;
					}
					case "--dir" -> {
						dir = require(next, a);
						i++;
					}
					case "--data-dir" -> {
						dataDir = require(next, a);
						i++;
					}
					case "--name" -> {
						overrideName = require(next, a);
						i++;
					}
					case "--port" -> {
						overridePort = parseInt(require(next, a), a);
						i++;
					}
					case "--maxPlayers" -> {
						overrideMax = parseInt(require(next, a), a);
						i++;
					}
					case "--world" -> {
						overrideWorld = require(next, a);
						i++;
					}
					case "--password" -> {
						overridePassword = require(next, a);
						i++;
					}
					case "--autoSaveMinutes" -> {
						overrideAutoSave = parseInt(require(next, a), a);
						i++;
					}
					case "--help", "-h" -> {
						out.accept("Usage: ServerMain (--profile <id> [--data-dir <dir>] | --dir <profile-dir>) [--name N] [--port N] [--maxPlayers N] [--world W] [--password P]");
						return 0;
					}
					default -> {
						out.accept("Unknown option: " + a);
						return 2;
					}
				}
			} catch (IllegalArgumentException e) {
				out.accept("Error: " + e.getMessage());
				return 2;
			}
		}

		ServerManager manager = null;
		DedicatedServer server;
		String id;
		try {
			if (profileId != null) {
				EarthflaxPaths paths = dataDir != null && !dataDir.isBlank() ? EarthflaxPaths.of(Paths.get(dataDir)) : EarthflaxPaths.user();
				paths.ensureDirectories();
				manager = new ServerManager(paths);
				ServerProfile profile = manager.profile(profileId);
				if (profile == null) {
					out.accept("Error: no server profile '" + profileId + "' in " + paths.serverConfigDir());
					return 1;
				}
				if (applyOverrides(profile.config(), overrideName, overridePort, overrideMax, overrideWorld, overrideAutoSave)) {
					profile.saveConfig();
				}
				if (overridePassword != null) {
					profile.secrets().setPassword(overridePassword);
				}
				server = manager.start(profileId);
				id = profileId;
			} else if (dir != null) {
				ServerProfile profile = ServerProfile.load(Paths.get(dir));
				if (applyOverrides(profile.config(), overrideName, overridePort, overrideMax, overrideWorld, overrideAutoSave)) {
					profile.saveConfig();
				}
				if (overridePassword != null) {
					profile.secrets().setPassword(overridePassword);
				}
				Path logFile = profile.dir().resolve("logs").resolve("server.log");
				ServerLog log = new ServerLog(logFile, out);
				server = new DedicatedServer(profile, log);
				server.start();
				id = profile.id();
			} else {
				out.accept("Error: specify --profile <id> or --dir <profile-dir>");
				return 2;
			}
		} catch (IOException | IllegalArgumentException e) {
			out.accept("Error: " + (e.getMessage() == null ? e.toString() : e.getMessage()));
			if (manager != null) {
				manager.close();
			}
			return 1;
		}

		final ServerManager mgr = manager;
		final DedicatedServer running = server;
		out.accept("EARTHFLAX_SERVER_READY name=\"" + running.config().name() + "\" port=" + running.port()
			+ " profile=" + id + " world=" + running.world().name() + " mode=" + running.config().gameMode()
			+ " maxPlayers=" + running.config().maxPlayers());

		Runtime.getRuntime().addShutdownHook(new Thread(() -> {
			if (mgr != null) {
				mgr.stop(id);
				mgr.close();
			} else {
				running.stop();
				running.log().close();
			}
		}, "earthflax-shutdown"));

		Thread console = new Thread(() -> {
			try (BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
				String line;
				while ((line = reader.readLine()) != null) {
					String trimmed = line.trim();
					if (trimmed.isEmpty()) {
						continue;
					}
					if (mgr != null) {
						mgr.command(id, trimmed);
					} else {
						running.handleConsoleCommand(trimmed);
					}
				}
			} catch (IOException ignored) {
				// stdin closed: keep serving as a background process
			}
		}, "earthflax-console");
		console.setDaemon(true);
		console.start();

		// Wait until the server has stopped (console /stop, or a shutdown signal).
		while (running.isRunning()) {
			try {
				Thread.sleep(150);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				break;
			}
		}
		if (mgr != null) {
			mgr.close();
		} else {
			running.log().close();
		}
		out.accept("Server stopped.");
		return 0;
	}

	private static boolean applyOverrides(ServerConfig config, String name, Integer port, Integer maxPlayers, String world, Integer autoSave) {
		boolean changed = false;
		if (name != null) {
			config.name(name);
			changed = true;
		}
		if (port != null) {
			config.port(port);
			changed = true;
		}
		if (maxPlayers != null) {
			config.maxPlayers(maxPlayers);
			changed = true;
		}
		if (world != null) {
			config.world(world);
			changed = true;
		}
		if (autoSave != null) {
			config.autoSaveMinutes(autoSave);
			changed = true;
		}
		return changed;
	}

	private static String require(String value, String option) {
		if (value == null) {
			throw new IllegalArgumentException(option + " needs a value");
		}
		return value;
	}

	private static int parseInt(String value, String option) {
		try {
			return Integer.parseInt(value.trim());
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException(option + " expects a whole number, got '" + value + "'");
		}
	}
}
