package com.earthflax.game;

import com.earthflax.common.identity.IdentityStore;
import com.earthflax.common.identity.PlayerIdentity;
import com.earthflax.common.networking.ServerAddress;
import com.earthflax.common.paths.EarthflaxPaths;
import com.earthflax.common.settings.PlayerSettings;
import com.earthflax.networking.GameClient;

import java.security.SecureRandom;
import java.time.Instant;

/**
 * Entry point for the earthflax game client. Launched by the CLI ("Play",
 * "Join Server", Server Browser, Studio playtest) or directly:
 * {@code game [--world <name>] | [--server host:port] [--password pw]}.
 */
public final class GameMain {

	private GameMain() {
	}

	public static void main(String[] args) {
		System.exit(run(args));
	}

	/** Runs the client and returns a process exit code (0 = clean exit). */
	public static int run(String[] args) {
		GameOptions options;
		try {
			options = GameOptions.parse(args);
		} catch (IllegalArgumentException e) {
			if (e.getMessage() != null && !e.getMessage().isEmpty()) {
				System.err.println("error: " + e.getMessage());
			}
			System.err.println(GameOptions.USAGE);
			return 2;
		}

		EarthflaxPaths paths;
		PlayerIdentity identity;
		PlayerSettings settings;
		try {
			paths = EarthflaxPaths.userOrThrow();
			paths.ensureDirectories();
			IdentityStore store = new IdentityStore(paths);
			identity = store.load();
			if (identity == null) {
				// The CLI normally creates the identity during onboarding; keep direct launches working.
				String name = "Player" + (1000 + new SecureRandom().nextInt(9000));
				identity = PlayerIdentity.newIdentity(name, Instant.now());
				store.save(identity);
			}
			settings = new PlayerSettings(paths).load();
		} catch (Exception e) {
			System.err.println("error: " + friendly(e));
			return 1;
		}

		GameSession session;
		try {
			if (options.server != null) {
				ServerAddress addr = ServerAddress.parse(options.server);
				int timeout = Math.max(1000, Math.min(60000, settings.connectTimeoutSeconds() * 1000));
				session = NetworkSession.connect(addr, identity, options.password, paths, timeout);
			} else {
				String world = options.world != null ? options.world : settings.defaultWorld();
				session = LocalSession.open(paths, world, identity, options.noSave, settings.dayNightCycleSpeedMinutes());
			}
		} catch (GameClient.ServerRejectException e) {
			String message = e.getMessage() == null || e.getMessage().isBlank() ? e.code() : e.getMessage();
			System.err.println("Could not join " + options.server + ": " + message);
			return 3;
		} catch (Exception e) {
			System.err.println("error: " + friendly(e));
			return 1;
		}

		try (GameApp app = new GameApp(options, paths, settings, identity)) {
			app.setSession(session);
			int code = app.run();
			if (options.smoke && options.screenshot != null && code == 0) {
				System.out.println("smoke ok: " + options.screenshot.toAbsolutePath());
			}
			return code;
		} catch (Exception e) {
			System.err.println("error: " + friendly(e));
			try {
				session.close();
			} catch (RuntimeException ignored) {
				// Already closed or never opened.
			}
			return 1;
		}
	}

	private static String friendly(Throwable e) {
		String m = e.getMessage();
		return m == null || m.isBlank() ? e.getClass().getSimpleName() : m;
	}
}
