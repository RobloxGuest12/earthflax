package com.earthflax.common.player;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Local social data: friends and "recently played with" players. Everything
 * is stored on this computer; no central friends service is required.
 */
public final class SocialStore {

	private final Path file;
	private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
	private final Map<String, KnownPlayer> known = new LinkedHashMap<>();

	public SocialStore(Path file) {
		this.file = file;
	}

	public synchronized SocialStore load() {
		known.clear();
		if (!Files.isRegularFile(file)) {
			return this;
		}
		try (Reader reader = Files.newBufferedReader(file)) {
			Stored stored = gson.fromJson(reader, Stored.class);
			if (stored != null && stored.players != null) {
				for (KnownPlayer p : stored.players) {
					if (p != null && p.playerId != null && p.playerId.length() <= 64) {
						known.put(p.playerId, p);
					}
				}
			}
		} catch (IOException | RuntimeException ignored) {
			// A corrupt social file just starts empty.
		}
		return this;
	}

	public synchronized void save() throws IOException {
		Path parent = file.toAbsolutePath().getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Stored stored = new Stored();
		stored.players.addAll(known.values());
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		try (Writer writer = Files.newBufferedWriter(tmp)) {
			gson.toJson(stored, writer);
		}
		Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	/** Records meeting a player on a server (increments the meeting counter and refreshes the name). */
	public synchronized void recordSeen(UUID playerId, String username, String serverName) {
		if (playerId == null || username == null || username.isBlank()) {
			return;
		}
		String key = playerId.toString();
		KnownPlayer p = known.computeIfAbsent(key, k -> new KnownPlayer());
		p.playerId = key;
		p.username = username.trim();
		p.lastServer = serverName == null ? "" : serverName;
		p.lastSeenMs = System.currentTimeMillis();
		p.meetings++;
	}

	public synchronized void setFriend(UUID playerId, boolean friend) {
		KnownPlayer p = known.get(playerId.toString());
		if (p != null) {
			p.friend = friend;
		}
	}

	public synchronized boolean isFriend(UUID playerId) {
		KnownPlayer p = known.get(playerId.toString());
		return p != null && p.friend;
	}

	/** All known players, most recently seen first. */
	public synchronized List<KnownPlayer> all() {
		List<KnownPlayer> list = new ArrayList<>(known.values());
		list.sort(Comparator.comparingLong((KnownPlayer p) -> p.lastSeenMs).reversed());
		return list;
	}

	public synchronized List<KnownPlayer> friends() {
		List<KnownPlayer> list = new ArrayList<>();
		for (KnownPlayer p : known.values()) {
			if (p.friend) {
				list.add(p);
			}
		}
		list.sort(Comparator.comparing((KnownPlayer p) -> p.username == null ? "" : p.username.toLowerCase()));
		return list;
	}

	/** Case-insensitive search over usernames and Player IDs. */
	public synchronized List<KnownPlayer> search(String query) {
		String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
		List<KnownPlayer> result = new ArrayList<>();
		for (KnownPlayer p : all()) {
			if (q.isEmpty() || (p.username != null && p.username.toLowerCase(Locale.ROOT).contains(q))
				|| (p.playerId != null && p.playerId.toLowerCase(Locale.ROOT).contains(q))) {
				result.add(p);
			}
		}
		return result;
	}

	/** Mutable record stored as JSON. */
	public static final class KnownPlayer {
		public String playerId;
		public String username;
		public String lastServer;
		public long lastSeenMs;
		public int meetings;
		public boolean friend;

		public UUID uuid() {
			try {
				return UUID.fromString(playerId);
			} catch (RuntimeException e) {
				return null;
			}
		}
	}

	private static final class Stored {
		List<KnownPlayer> players = new ArrayList<>();
	}
}
