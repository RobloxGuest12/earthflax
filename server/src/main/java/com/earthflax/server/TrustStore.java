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
import java.util.List;
import java.util.UUID;

/**
 * Server-side list of trusted Player IDs ({@code trusted.json}). A player is
 * treated as trusted only when their Player ID is on this list <em>and</em>
 * they present a valid signed credential for it, so the list can be revoked
 * at any time by the server owner.
 */
public final class TrustStore {

	public static final String FILE_NAME = "trusted.json";
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private final Path file;
	private final List<Trusted> entries = new ArrayList<>();

	public TrustStore(Path file) {
		this.file = file;
	}

	public synchronized TrustStore load() {
		entries.clear();
		if (!Files.isRegularFile(file)) {
			return this;
		}
		try (Reader reader = Files.newBufferedReader(file)) {
			Stored stored = GSON.fromJson(reader, Stored.class);
			if (stored != null && stored.players != null) {
				for (Trusted t : stored.players) {
					if (t != null && t.playerId != null) {
						entries.add(t);
					}
				}
			}
		} catch (IOException | RuntimeException ignored) {
			// empty on corrupt file
		}
		return this;
	}

	public synchronized void save() throws IOException {
		Path parent = file.toAbsolutePath().getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Stored stored = new Stored();
		stored.players.addAll(entries);
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		try (Writer writer = Files.newBufferedWriter(tmp)) {
			GSON.toJson(stored, writer);
		}
		Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	public synchronized void add(UUID playerId, String username, String trustedBy) throws IOException {
		entries.removeIf(t -> t.playerId.equals(playerId.toString()));
		Trusted t = new Trusted();
		t.playerId = playerId.toString();
		t.username = username == null ? "" : username;
		t.trustedBy = trustedBy == null ? "server" : trustedBy;
		t.trustedAtMs = System.currentTimeMillis();
		entries.add(t);
		save();
	}

	public synchronized boolean remove(UUID playerId) throws IOException {
		boolean removed = entries.removeIf(t -> t.playerId.equals(playerId.toString()));
		if (removed) {
			save();
		}
		return removed;
	}

	public synchronized boolean contains(UUID playerId) {
		if (playerId == null) {
			return false;
		}
		for (Trusted t : entries) {
			if (t.playerId.equals(playerId.toString())) {
				return true;
			}
		}
		return false;
	}

	public synchronized List<Trusted> all() {
		return new ArrayList<>(entries);
	}

	public static final class Trusted {
		public String playerId;
		public String username;
		public String trustedBy;
		public long trustedAtMs;
	}

	private static final class Stored {
		List<Trusted> players = new ArrayList<>();
	}
}
