package com.earthflax.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * Persistent ban list for one server profile ({@code bans.json}). Bans are
 * keyed by Player ID; temporary bans carry an expiry timestamp.
 */
public final class BanList {

	public static final String FILE_NAME = "bans.json";
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private final Path file;
	private final List<Ban> bans = new ArrayList<>();

	public BanList(Path file) {
		this.file = file;
	}

	public synchronized BanList load() {
		bans.clear();
		if (!Files.isRegularFile(file)) {
			return this;
		}
		try (Reader reader = Files.newBufferedReader(file)) {
			Stored stored = GSON.fromJson(reader, Stored.class);
			if (stored != null && stored.bans != null) {
				for (Ban b : stored.bans) {
					if (b != null && b.playerId != null) {
						bans.add(b);
					}
				}
			}
		} catch (IOException | RuntimeException ignored) {
			// A corrupt ban list starts empty rather than blocking the server.
		}
		return this;
	}

	public synchronized void save() throws IOException {
		Path parent = file.toAbsolutePath().getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Stored stored = new Stored();
		stored.bans.addAll(bans);
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		try (Writer writer = Files.newBufferedWriter(tmp)) {
			GSON.toJson(stored, writer);
		}
		Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	/**
	 * Adds (or replaces) a ban.
	 *
	 * @param durationMillis positive for a temporary ban, 0 or negative for a permanent ban
	 */
	public synchronized Ban add(UUID playerId, String username, String reason, long durationMillis, String bannedBy)
		throws IOException {
		bans.removeIf(b -> b.playerId.equals(playerId.toString()));
		long now = System.currentTimeMillis();
		Ban ban = new Ban();
		ban.playerId = playerId.toString();
		ban.username = username == null ? "" : username;
		ban.reason = reason == null || reason.isBlank() ? "No reason given" : reason;
		ban.bannedBy = bannedBy == null ? "server" : bannedBy;
		ban.createdAtMs = now;
		ban.expiresAtMs = durationMillis > 0 ? now + durationMillis : 0L;
		bans.add(ban);
		save();
		return ban;
	}

	public synchronized boolean remove(UUID playerId) throws IOException {
		boolean removed = bans.removeIf(b -> b.playerId.equals(playerId.toString()));
		if (removed) {
			save();
		}
		return removed;
	}

	/** Returns the active ban for a Player ID, or null. Expired temporary bans are pruned. */
	public synchronized Ban activeBan(UUID playerId, long nowMs) {
		if (playerId == null) {
			return null;
		}
		boolean pruned = false;
		for (Iterator<Ban> it = bans.iterator(); it.hasNext(); ) {
			Ban b = it.next();
			if (b.expired(nowMs)) {
				it.remove();
				pruned = true;
			}
		}
		if (pruned) {
			try {
				save();
			} catch (IOException ignored) {
				// keep running with the in-memory pruned list
			}
		}
		for (Ban b : bans) {
			if (b.playerId.equals(playerId.toString())) {
				return b;
			}
		}
		return null;
	}

	public synchronized List<Ban> all() {
		return new ArrayList<>(bans);
	}

	/** One ban entry, stored as JSON. */
	public static final class Ban {
		public String playerId;
		public String username;
		public String reason;
		public String bannedBy;
		public long createdAtMs;
		/** 0 means permanent. */
		public long expiresAtMs;

		public boolean permanent() {
			return expiresAtMs <= 0L;
		}

		public boolean expired(long nowMs) {
			return !permanent() && nowMs >= expiresAtMs;
		}

		public UUID uuid() {
			try {
				return UUID.fromString(playerId);
			} catch (RuntimeException e) {
				return null;
			}
		}

		public String describe() {
			String who = username == null || username.isBlank() ? playerId : username + " (" + playerId + ")";
			String until = permanent() ? "permanently" : "until " + java.time.Instant.ofEpochMilli(expiresAtMs);
			return who + " banned " + until + " by " + bannedBy + ": " + reason;
		}
	}

	private static final class Stored {
		List<Ban> bans = new ArrayList<>();
	}
}
