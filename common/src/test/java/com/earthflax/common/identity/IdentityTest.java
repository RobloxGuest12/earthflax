package com.earthflax.common.identity;

import com.earthflax.common.paths.EarthflaxPaths;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class IdentityTest {

	@Test
	void firstLaunchCreatesPersistentIdentityAndRenameKeepsPlayerId(@TempDir Path dir) throws IOException {
		EarthflaxPaths paths = EarthflaxPaths.of(dir);
		paths.ensureDirectories();
		IdentityStore store = new IdentityStore(paths);
		assertNull(store.load());

		PlayerIdentity placeholder = store.loadOrCreate(null, Instant.now());
		assertNotNull(placeholder.playerId());
		assertEquals("", placeholder.username());

		PlayerIdentity alex = placeholder.withUsername("Alex");
		store.save(alex);

		PlayerIdentity renamed = alex.withUsername("AlexRenamed");
		store.save(renamed);

		// "Next launch"
		PlayerIdentity reloaded = new IdentityStore(paths).load();
		assertNotNull(reloaded);
		assertEquals(alex.playerId(), reloaded.playerId());
		assertEquals("AlexRenamed", reloaded.username());

		// loadOrCreate keeps the existing identity
		assertEquals(alex.playerId(), store.loadOrCreate(UUID.randomUUID(), Instant.now()).playerId());
	}

	@Test
	void exportImportBackupRestore(@TempDir Path dir) throws IOException {
		EarthflaxPaths paths = EarthflaxPaths.of(dir);
		paths.ensureDirectories();
		IdentityStore store = new IdentityStore(paths);
		PlayerIdentity original = PlayerIdentity.newIdentity("Builder", Instant.parse("2026-01-02T03:04:05Z"));
		original.avatar().setHat("crown");
		original.avatar().setFace("cool");
		store.save(original);

		Path exported = paths.exportsDir().resolve("my-identity.json");
		store.exportTo(exported, original);
		assertTrue(Files.isRegularFile(exported));

		// Another computer
		Path otherDir = dir.resolve("other-pc");
		EarthflaxPaths otherPaths = EarthflaxPaths.of(otherDir);
		otherPaths.ensureDirectories();
		IdentityStore otherStore = new IdentityStore(otherPaths);
		PlayerIdentity imported = otherStore.importFrom(exported);
		assertEquals(original.playerId(), imported.playerId());
		assertEquals("Builder", imported.username());
		assertEquals("crown", imported.avatar().hat());
		assertEquals(original.playerId(), otherStore.load().playerId());

		// Backup and restore on the original store
		Path backup = store.createBackup(paths);
		assertTrue(Files.isRegularFile(backup));
		assertTrue(store.listBackups(paths).contains(backup));

		store.save(original.withUsername("Changed"));
		assertEquals("Changed", store.load().username());
		PlayerIdentity restored = store.restoreFromBackup(paths);
		assertEquals("Builder", restored.username());
		assertEquals(original.playerId(), restored.playerId());
	}

	@Test
	void importingInvalidIdentityFailsAndKeepsCurrentOne(@TempDir Path dir) throws IOException {
		EarthflaxPaths paths = EarthflaxPaths.of(dir);
		paths.ensureDirectories();
		IdentityStore store = new IdentityStore(paths);
		PlayerIdentity current = PlayerIdentity.newIdentity("Keeper", Instant.now());
		store.save(current);

		Path bogus = dir.resolve("bogus.json");
		Files.writeString(bogus, "{\"playerId\":\"not-a-uuid\",\"username\":\"x\"}");
		assertThrows(IOException.class, () -> store.importFrom(bogus));
		Files.writeString(bogus, "{}");
		assertThrows(IOException.class, () -> store.importFrom(bogus));
		assertEquals("Keeper", store.load().username());
		assertEquals(current.playerId(), store.load().playerId());
	}

	@Test
	void usernameRules() {
		assertNull(UsernameValidation.check("Alex"));
		assertNull(UsernameValidation.check("builder_2009"));
		assertNotNull(UsernameValidation.check(null));
		assertNotNull(UsernameValidation.check(""));
		assertNotNull(UsernameValidation.check("ab"));
		assertNotNull(UsernameValidation.check("a".repeat(21)));
		assertNotNull(UsernameValidation.check("has space"));
		assertNotNull(UsernameValidation.check("bad-name"));
		assertNotNull(UsernameValidation.check("1builder"));
		assertNotNull(UsernameValidation.check("admin"));
		assertNotNull(UsernameValidation.check("SYSTEM"));
	}

	@Test
	void avatarRoundTripAndSanitizing() {
		AvatarConfig a = new AvatarConfig();
		a.setHead("#ff00aa");
		a.setFace("wink");
		assertEquals("FF00AA", a.head());
		assertThrows(IllegalArgumentException.class, () -> a.setHead("red"));
		a.setHat("not-a-hat");
		assertEquals("none", a.hat());
		AvatarConfig copy = a.copy();
		copy.setFace("shades");
		assertEquals("wink", a.face());
		assertEquals("FF00AA", copy.head());
		assertNotEquals(a, copy);
	}
}
