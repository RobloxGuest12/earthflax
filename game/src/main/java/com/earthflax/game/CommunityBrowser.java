package com.earthflax.game;

import com.earthflax.common.world.WorldData;
import java.io.IOException;

/**
 * Community browser: lists .efx project files from the user's community
 * directory (~/.earthflax/community). Used by the CLI "Community" entry
 * and optionally by the Game Browser for discovery of shared games.
 */
public final class CommunityBrowser {

	private CommunityBrowser() {
	}

	/** Returns the user's community directory. */
	public static String getCommunityDir() {
		String prop = System.getProperty("earthflax.dataDir");
		if (prop != null && !prop.isBlank()) {
			return prop + "/community";
		}
		return System.getProperty("user.home") + "/.earthflax/community";
	}

	/** Lists the names of .efx project files in the community directory. */
	public static String[] listCommunityProjects() {
		String dir = getCommunityDir();
	 java.io.File f = new java.io.File(dir);
		if (!f.exists()) {
			return new String[0];
		}
		String[] files = f.list((dir1, name) -> name.toLowerCase().endsWith(".efx"));
		if (files == null) {
			return new String[0];
		}
		// Sort descending so newest/most recently modified appear first
		java.util.Arrays.sort(files, (a, b) -> {
			long ta = new java.io.File(dir, a).lastModified();
			long tb = new java.io.File(dir, b).lastModified();
			return Long.compare(tb, ta);
		});
		return files;
	}

	/** Loads a community project file from the community directory. */
	public static com.earthflax.common.project.ProjectFile loadCommunityProject(String projectName) throws IOException {
		String dir = getCommunityDir();
		java.io.File file = new java.io.File(dir, projectName);
		if (!file.exists()) {
			throw new IllegalArgumentException("Community project not found: " + projectName);
		}
		return com.earthflax.common.project.ProjectFile.load(file.toPath());
	}

	/** Saves a project to the community directory. */
	public static void saveCommunityProject(WorldData world, String projectName, String description) throws IOException {
		String dir = getCommunityDir();
		java.io.File dirFile = new java.io.File(dir);
		if (!dirFile.exists()) {
			dirFile.mkdirs();
		}
		String slug = projectName.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "_");
		String fileName = slug + ".efx";
		java.io.File file = new java.io.File(dirFile, fileName);
		// Avoid overwriting existing files
		if (file.exists()) {
			file = new java.io.File(dirFile, projectName + "_" + System.currentTimeMillis() % 1000 + ".efx");
		}
		com.earthflax.common.project.ProjectFile project =
			com.earthflax.common.project.ProjectFile.create(projectName, null, null, world);
		project.description(description);
		project.save(file.toPath());
	}
}
