package com.earthflax.common.security;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Client-side store of signed credentials issued by trusted servers, keyed by
 * the server's public-key fingerprint. Credentials are only sent back to the
 * server that issued them.
 */
public final class CredentialStore {

	private final Path file;
	private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
	private final Map<String, Entry> entries = new LinkedHashMap<>();

	public CredentialStore(Path file) {
		this.file = file;
	}

	public synchronized CredentialStore load() {
		entries.clear();
		if (!Files.isRegularFile(file)) {
			return this;
		}
		try (Reader reader = Files.newBufferedReader(file)) {
			Stored stored = gson.fromJson(reader, Stored.class);
			if (stored != null && stored.credentials != null) {
				entries.putAll(stored.credentials);
			}
		} catch (IOException | RuntimeException ignored) {
			// A corrupt credential store simply means no credentials are available.
		}
		return this;
	}

	public synchronized void save() throws IOException {
		Path parent = file.toAbsolutePath().getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		Stored stored = new Stored();
		stored.credentials.putAll(entries);
		try (Writer writer = Files.newBufferedWriter(tmp)) {
			gson.toJson(stored, writer);
		}
		Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	public synchronized void put(String serverFingerprint, String token, String serverName) {
		entries.put(serverFingerprint, new Entry(token, serverName, System.currentTimeMillis()));
	}

	public synchronized String tokenFor(String serverFingerprint) {
		Entry e = entries.get(serverFingerprint);
		return e == null ? null : e.token;
	}

	public synchronized Map<String, Entry> all() {
		return new LinkedHashMap<>(entries);
	}

	public synchronized boolean remove(String serverFingerprint) {
		return entries.remove(serverFingerprint) != null;
	}

	public record Entry(String token, String serverName, long savedAtMs) {
	}

	private static final class Stored {
		Map<String, Entry> credentials = new LinkedHashMap<>();
	}

	/** Fingerprint embedded in a token, or null when the token is malformed. */
	public static String fingerprintOf(String token) {
		IdentityCredential.Claims claims = IdentityCredential.peek(token);
		return claims == null ? null : claims.server();
	}
}
