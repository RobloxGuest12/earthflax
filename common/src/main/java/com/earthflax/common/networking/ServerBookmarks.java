package com.earthflax.common.networking;

import com.earthflax.common.paths.EarthflaxPaths;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Favorites and recently-joined servers.
 *
 * <p>Both are purely local data. Joining a server does not require any
 * central service; discovery via public directories is an opt-in feature.
 */
public final class ServerBookmarks {

	public static final String FILE_NAME = "server_bookmarks.json";

	private final Path file;
	private final Gson gson;

	private final Map<String, Bookmark> favorites = new LinkedHashMap<>();
	private final List<String> recentlyJoined = new ArrayList<>();

	private static final int MAX_RECENT = 12;

	public ServerBookmarks(Path file) {
		this.file = file;
		this.gson = new GsonBuilder().setPrettyPrinting().create();
	}

	public ServerBookmarks(EarthflaxPaths paths) {
		this(paths.serverBookmarksFile());
	}

	public synchronized ServerBookmarks load() {
		if (!Files.isRegularFile(file)) {
			return this;
		}
		try (Reader reader = Files.newBufferedReader(file)) {
			Record record = gson.fromJson(reader, Record.class);
			if (record != null) {
				this.favorites.clear();
				if (record.favorites != null) {
					for (Bookmark b : record.favorites) {
						this.favorites.put(b.address, b);
					}
				}
				this.recentlyJoined.clear();
				if (record.recentlyJoined != null) {
					this.recentlyJoined.addAll(record.recentlyJoined);
				}
			}
		} catch (IOException | RuntimeException e) {
			// Fall back to an empty bookmark list.
		}
		return this;
	}

	public synchronized void save() throws IOException {
		Files.createDirectories(file.getParent());
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		try (Writer writer = Files.newBufferedWriter(tmp)) {
			gson.toJson(record(), writer);
		}
		Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	/** Adds a favorite keyed by its connection string. */
	public synchronized void addFavorite(ServerAddress address, String label) {
		favorites.put(address.toConnectionTarget(), new Bookmark(address.toConnectionTarget(), label, Instant.now()));
	}

	public synchronized void removeFavorite(String connectionTarget) {
		favorites.remove(connectionTarget);
	}

	public synchronized List<Bookmark> favorites() {
		return new ArrayList<>(favorites.values());
	}

	public synchronized boolean isFavorite(String connectionTarget) {
		return favorites.containsKey(connectionTarget);
	}

	/** Records a successful join, keeping the most recent {@value MAX_RECENT} entries. */
	public synchronized void addRecent(ServerAddress address) {
		String key = address.toConnectionTarget();
		recentlyJoined.remove(key);
		recentlyJoined.add(0, key);
		while (recentlyJoined.size() > MAX_RECENT) {
			recentlyJoined.remove(recentlyJoined.size() - 1);
		}
	}

	public synchronized List<String> recentlyJoined() {
		return new ArrayList<>(recentlyJoined);
	}

	private Record record() {
		return new Record(new ArrayList<>(favorites.values()), new ArrayList<>(recentlyJoined));
	}

	/** A named favorite entry. */
	public record Bookmark(String address, String label, Instant addedAt) {
	}

	private record Record(List<Bookmark> favorites, List<String> recentlyJoined) {
	}
}
