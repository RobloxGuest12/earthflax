package com.earthflax.common.identity;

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
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Persists the local player identity as JSON.
 *
 * <p>The identity file is plain JSON on purpose: it can be read, copied and
 * backed up by the user. That is a feature (transfer between computers,
 * restore after reinstall) but also means it is <em>not</em> cryptographic
 * proof of identity - anyone with the file can use that Player ID. Servers
 * that need stronger guarantees can optionally require signed identity
 * credentials (see {@code documentation/IDENTITY.md}).
 */
public final class IdentityStore {

	public static final String IDENTITY_FILE_NAME = "identity.json";
	private static final DateTimeFormatter BACKUP_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

	private final Path file;
	private final Gson gson;

	public IdentityStore(Path file) {
		this.file = file;
		this.gson = new GsonBuilder().setPrettyPrinting().create();
	}

	public IdentityStore(EarthflaxPaths paths) {
		this(paths.identityFile());
	}

	public Path file() {
		return file;
	}

	/** Loads the stored identity, or null when no identity exists yet. */
	public synchronized PlayerIdentity load() {
		if (!Files.isRegularFile(file)) {
			return null;
		}
		try (Reader reader = Files.newBufferedReader(file)) {
			Record record = gson.fromJson(reader, Record.class);
			if (record == null || record.playerId == null || record.username == null) {
				return null;
			}
			return record.toIdentity();
		} catch (IOException | RuntimeException e) {
			throw new IllegalStateException("stored identity is unreadable: " + file, e);
		}
	}

	/** Writes the identity to disk, creating parent directories. */
	public synchronized void save(PlayerIdentity identity) throws IOException {
		Files.createDirectories(file.getParent());
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		try (Writer writer = Files.newBufferedWriter(tmp)) {
			gson.toJson(new Record(identity), writer);
		}
		Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	/**
	 * Returns the stored identity, or persists a placeholder identity (UUID
	 * fixed, empty username) when the player has never set one. The caller
	 * asks the player for a username and then re-saves via {@link #save}.
	 */
	public synchronized PlayerIdentity loadOrCreate(UUID playerId, Instant createdAt) throws IOException {
		PlayerIdentity existing = load();
		if (existing != null) {
			return existing;
		}
		PlayerIdentity fresh = PlayerIdentity.builder()
			.playerId(playerId == null ? UUID.randomUUID() : playerId)
			.username("")
			.displayName("")
			.avatar(new AvatarConfig())
			.createdAt(createdAt == null ? Instant.now() : createdAt)
			.build();
		save(fresh);
		return fresh;
	}

	/** Exports the identity to a portable JSON file (transfer to another machine). */
	public void exportTo(Path destination, PlayerIdentity identity) throws IOException {
		Path parent = destination.toAbsolutePath().getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Path tmp = destination.resolveSibling(destination.getFileName() + ".tmp");
		try (Writer writer = Files.newBufferedWriter(tmp)) {
			gson.toJson(new Record(identity), writer);
		}
		Files.move(tmp, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	/**
	 * Imports an identity from a portable JSON file, validating it, backing up
	 * the current local identity (if any) and storing the imported one.
	 */
	public synchronized PlayerIdentity importFrom(Path source) throws IOException {
		PlayerIdentity imported;
		try (Reader reader = Files.newBufferedReader(source)) {
			Record record = gson.fromJson(reader, Record.class);
			if (record == null || record.playerId == null || record.username == null || record.username.isBlank()) {
				throw new IOException("not a valid earthflax identity file: " + source);
			}
			if (record.username.length() > 32) {
				throw new IOException("identity file has an invalid username: " + source);
			}
			try {
				imported = record.toIdentity();
			} catch (RuntimeException e) {
				throw new IOException("identity file is malformed: " + e.getMessage(), e);
			}
		}
		PlayerIdentity current = null;
		try {
			current = load();
		} catch (IllegalStateException ignored) {
			// A corrupt current identity must not block importing a good one.
		}
		if (current != null) {
			// Keep the previous identity in backups so an import is reversible.
			Path safety = backupsDirFor(source).resolve("identity-before-import-" + current.playerId() + ".json");
			Files.createDirectories(safety.getParent());
			Files.copy(file, safety, StandardCopyOption.REPLACE_EXISTING);
		}
		save(imported);
		return imported;
	}

	/**
	 * Copies the current identity file into the backups directory using a
	 * timestamped name.
	 */
	public Path createBackup(EarthflaxPaths paths) throws IOException {
		PlayerIdentity identity = load();
		if (identity == null) {
			throw new IOException("no identity to back up");
		}
		Path backupDir = paths.backupsDir();
		Files.createDirectories(backupDir);
		String stamp = LocalDateTime.now().format(BACKUP_STAMP);
		Path backupFile = backupDir.resolve("identity-" + identity.playerId() + "-" + stamp + ".json");
		int suffix = 1;
		while (Files.exists(backupFile)) {
			backupFile = backupDir.resolve("identity-" + identity.playerId() + "-" + stamp + "-" + (suffix++) + ".json");
		}
		Files.copy(file, backupFile, StandardCopyOption.REPLACE_EXISTING);
		return backupFile;
	}

	/** Lists identity backups, newest first. */
	public List<Path> listBackups(EarthflaxPaths paths) throws IOException {
		Path backupDir = paths.backupsDir();
		if (!Files.isDirectory(backupDir)) {
			return List.of();
		}
		List<Path> result = new ArrayList<>();
		try (var stream = Files.list(backupDir)) {
			stream.filter(p -> p.getFileName().toString().startsWith("identity-"))
				.filter(Files::isRegularFile)
				.forEach(result::add);
		}
		result.sort(Comparator.comparingLong((Path p) -> {
			try {
				return Files.getLastModifiedTime(p).toMillis();
			} catch (IOException e) {
				return 0L;
			}
		}).reversed());
		return result;
	}

	/** Restores the most recent identity backup. */
	public synchronized PlayerIdentity restoreFromBackup(EarthflaxPaths paths) throws IOException {
		List<Path> backups = listBackups(paths);
		if (backups.isEmpty()) {
			throw new IOException("no identity backup found in " + paths.backupsDir());
		}
		return restoreFromBackup(backups.get(0));
	}

	/** Restores the identity from a specific backup or export file. */
	public synchronized PlayerIdentity restoreFromBackup(Path backupFile) throws IOException {
		if (!Files.isRegularFile(backupFile)) {
			throw new IOException("backup file not found: " + backupFile);
		}
		PlayerIdentity restored;
		try (Reader reader = Files.newBufferedReader(backupFile)) {
			Record record = gson.fromJson(reader, Record.class);
			if (record == null || record.playerId == null || record.username == null) {
				throw new IOException("not a valid earthflax identity backup: " + backupFile);
			}
			restored = record.toIdentity();
		} catch (RuntimeException e) {
			throw new IOException("identity backup is malformed: " + e.getMessage(), e);
		}
		Files.createDirectories(file.getParent());
		Files.copy(backupFile, file, StandardCopyOption.REPLACE_EXISTING);
		return restored;
	}

	/** Deletes the stored identity file. */
	public void delete() throws IOException {
		Files.deleteIfExists(file);
	}

	private Path backupsDirFor(Path source) {
		// Backups always live next to the data dir of this store (two levels up from identity.json).
		Path parent = file.toAbsolutePath().getParent();
		return parent == null ? Path.of("backups") : parent.resolve("backups");
	}

	private record Record(String schema, String playerId, String username, String displayName,
		AvatarConfig avatar, String createdAt, String note) {

		Record(PlayerIdentity i) {
			this("1.1",
				i.playerId().toString(),
				i.username(),
				i.displayName(),
				i.avatar().sanitized(),
				i.createdAt().toString(),
				i.note());
		}

		PlayerIdentity toIdentity() {
			AvatarConfig avatar = this.avatar == null ? new AvatarConfig() : this.avatar.sanitized();
			return PlayerIdentity.builder()
				.playerId(UUID.fromString(playerId))
				.username(username)
				.displayName(displayName)
				.avatar(avatar)
				.createdAt(Instant.parse(createdAt == null ? Instant.EPOCH.toString() : createdAt))
				.note(note)
				.build();
		}
	}
}
