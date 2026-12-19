package com.earthflax.common.paths;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Resolves earthflax's on-disk data layout.
 *
 * <p>By default the user data directory is {@code ~/.earthflax}. Tests and
 * embedded tools can override it by setting the system property
 * {@code earthflax.dataDir} or by passing an explicit root to the constructor.
 *
 * <pre>
 * ~/.earthflax/
 *   identity.json            accountless Player ID + username
 *   settings.json            local preferences
 *   server_bookmarks.json    favorites + recently joined
 *   social.json              friends + players met online
 *   credentials.json         signed credentials issued by trusted servers
 *   worlds/*.efworld         saved worlds
 *   projects/&lt;name&gt;/          earthflax Studio projects (.efx + world)
 *   community/*.efx          shared games (optional, user managed)
 *   servers/config/&lt;id&gt;/     server.properties, bans.json, secrets, logs
 *   backups/                 identity + world backups
 *   exports/                 identity exports
 *   screenshots/             in-game screenshots
 *   logs/                    CLI / game logs
 * </pre>
 */
public final class EarthflaxPaths {

	public static final String DATA_DIR_PROPERTY = "earthflax.dataDir";

	private final Path dataDir;
	private final Path worldsDir;
	private final Path serversDir;
	private final Path backupsDir;
	private final Path projectsDir;
	private final Path communityDir;
	private final Path exportsDir;
	private final Path screenshotsDir;

	private EarthflaxPaths(Path root) {
		this.dataDir = root;
		this.worldsDir = root.resolve("worlds");
		this.serversDir = root.resolve("servers");
		this.backupsDir = root.resolve("backups");
		this.projectsDir = root.resolve("projects");
		this.communityDir = root.resolve("community");
		this.exportsDir = root.resolve("exports");
		this.screenshotsDir = root.resolve("screenshots");
	}

	/** Returns paths rooted at the system property override or {@code ~/.earthflax}. */
	public static EarthflaxPaths user() {
		String override = System.getProperty(DATA_DIR_PROPERTY);
		if (override != null && !override.isBlank()) {
			return of(Paths.get(override));
		}
		Path root = Paths.get(System.getProperty("user.home"), ".earthflax");
		return of(root);
	}

	/** Returns paths rooted at an explicit directory. */
	public static EarthflaxPaths of(Path root) {
		return new EarthflaxPaths(root);
	}

	/** Creates all required directories and returns a verified instance. */
	public static EarthflaxPaths userOrThrow() throws IOException {
		EarthflaxPaths paths = user();
		paths.ensureDirectories();
		return paths;
	}

	public void ensureDirectories() throws IOException {
		for (Path dir : new Path[] {dataDir, worldsDir, serversDir, backupsDir, projectsDir, communityDir,
			exportsDir, screenshotsDir, serverConfigDir(), serverLogsDir()}) {
			createDirectories(dir);
		}
	}

	public Path dataDir() {
		return dataDir;
	}

	public Path worldsDir() {
		return worldsDir;
	}

	public Path serversDir() {
		return serversDir;
	}

	public Path backupsDir() {
		return backupsDir;
	}

	public Path projectsDir() {
		return projectsDir;
	}

	public Path communityDir() {
		return communityDir;
	}

	public Path exportsDir() {
		return exportsDir;
	}

	public Path screenshotsDir() {
		return screenshotsDir;
	}

	public Path identityFile() {
		return dataDir.resolve("identity.json");
	}

	public Path settingsFile() {
		return dataDir.resolve("settings.json");
	}

	public Path serverBookmarksFile() {
		return dataDir.resolve("server_bookmarks.json");
	}

	public Path socialFile() {
		return dataDir.resolve("social.json");
	}

	public Path credentialsFile() {
		return dataDir.resolve("credentials.json");
	}

	public Path serverConfigDir() {
		return serversDir.resolve("config");
	}

	public Path serverLogsDir() {
		return serversDir.resolve("logs");
	}

	/** Directory holding all persistent files for one hosted server profile. */
	public Path serverProfileDir(String profileId) {
		return serverConfigDir().resolve(profileId);
	}

	/** World file for a world name (without extension). */
	public Path worldFile(String name) {
		return worldsDir.resolve(name + ".efworld");
	}

	/** Resolves a world reference: an existing path, or a name inside worlds/. */
	public Path resolveWorld(String reference) {
		Path direct = Paths.get(reference);
		if (Files.isRegularFile(direct)) {
			return direct;
		}
		String fileName = reference.endsWith(".efworld") ? reference : reference + ".efworld";
		Path inWorlds = worldsDir.resolve(fileName);
		if (Files.isRegularFile(inWorlds)) {
			return inWorlds;
		}
		return direct;
	}

	private static void createDirectories(Path dir) throws IOException {
		try {
			Path created = Files.createDirectories(dir);
			if (created == null) {
				throw new IOException("failed to create " + dir);
			}
		} catch (java.nio.file.FileSystemException e) {
			throw new IOException("cannot create directory " + dir, e);
		}
	}

	@Override
	public String toString() {
		return "EarthflaxPaths[" + dataDir + "]";
	}

	public static File toFile(Path p) {
		return p.toFile();
	}
}
