package com.earthflax.common;

import com.earthflax.common.gameplay.GameMode;
import com.earthflax.common.networking.ServerAddress;
import com.earthflax.common.networking.ServerBookmarks;
import com.earthflax.common.paths.EarthflaxPaths;
import com.earthflax.common.player.SocialStore;
import com.earthflax.common.project.ProjectFile;
import com.earthflax.common.server.ServerConfig;
import com.earthflax.common.server.ServerSecrets;
import com.earthflax.common.world.WorldData;
import com.earthflax.common.world.WorldTemplates;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MiscCommonTest {

	@Test
	void serverAddressFormats() {
		assertEquals("play.example.com:27015", ServerAddress.parse("play.example.com").toConnectionTarget());
		assertEquals(27015, ServerAddress.parse("play.example.com:27015").port());
		assertEquals("192.168.1.50", ServerAddress.parse("192.168.1.50").host());
		assertEquals(27016, ServerAddress.parse("192.168.1.50:27016").port());
		assertEquals("localhost", ServerAddress.parse(" localhost ").host());
		assertEquals(25565, ServerAddress.parse("localhost:25565").port());
		assertEquals(27015, ServerAddress.parse("[::1]").port());
		assertEquals("::1", ServerAddress.parse("[::1]:27015").host());
		assertEquals("2001:db8::1", ServerAddress.parse("2001:db8::1").host());
		assertEquals(27015, ServerAddress.parse("2001:db8::1").port());
		assertThrows(IllegalArgumentException.class, () -> ServerAddress.parse(""));
		assertThrows(IllegalArgumentException.class, () -> ServerAddress.parse("host:0"));
		assertThrows(IllegalArgumentException.class, () -> ServerAddress.parse("host:70000"));
		assertThrows(IllegalArgumentException.class, () -> ServerAddress.parse("host:abc"));
		assertThrows(IllegalArgumentException.class, () -> ServerAddress.parse(":27015"));
		assertEquals(ServerAddress.parse("Play.Example.com:27015"), ServerAddress.parse("play.example.com:27015"));
	}

	@Test
	void bookmarksPersist(@TempDir Path dir) throws Exception {
		ServerBookmarks b = new ServerBookmarks(dir.resolve("bookmarks.json"));
		b.addFavorite(ServerAddress.parse("play.example.com"), "Example Server");
		b.addFavorite(ServerAddress.parse("192.168.1.5:27015"), "LAN");
		b.addRecent(ServerAddress.parse("localhost"));
		b.addRecent(ServerAddress.parse("localhost:27015"));
		b.save();

		ServerBookmarks loaded = new ServerBookmarks(dir.resolve("bookmarks.json")).load();
		assertEquals(2, loaded.favorites().size());
		assertTrue(loaded.isFavorite("play.example.com:27015"));
		assertEquals("localhost:27015", loaded.recentlyJoined().get(0));
		loaded.removeFavorite("play.example.com:27015");
		assertFalse(loaded.isFavorite("play.example.com:27015"));
	}

	@Test
	void serverConfigRoundTripAndMatching(@TempDir Path dir) throws Exception {
		ServerConfig c = ServerConfig.defaults();
		c.name("My earthflax Server");
		c.description("Test = description: with # symbols");
		c.port(27020);
		c.maxPlayers(32);
		c.passwordRequired(true);
		c.world("starter");
		c.motd("Welcome to earthflax!");
		c.gameMode("OBBY");
		c.addWhitelistEntry(UUID.randomUUID().toString());
		c.addWhitelistEntry("Alex");
		c.addBlacklistEntry("Troll");
		Path file = dir.resolve("server.properties");
		c.save(file);

		String text = Files.readString(file);
		assertTrue(text.contains("name=My earthflax Server\n"));
		assertTrue(text.contains("port=27020\n"));
		assertFalse(text.toLowerCase().contains("password="), "no plain password in server.properties");

		ServerConfig loaded = ServerConfig.load(file);
		assertEquals("My earthflax Server", loaded.name());
		assertEquals("Test = description: with # symbols", loaded.description());
		assertEquals(27020, loaded.port());
		assertEquals(32, loaded.maxPlayers());
		assertTrue(loaded.passwordRequired());
		assertEquals("starter", loaded.world());
		assertEquals("Welcome to earthflax!", loaded.motd());
		assertEquals("obby", loaded.gameMode());
		assertTrue(loaded.isWhitelistEnabled());
		assertTrue(loaded.isWhitelisted(UUID.randomUUID(), "alex"));
		String idEntry = loaded.whitelist().stream().filter(e -> e.length() == 36).findFirst().orElseThrow();
		assertTrue(loaded.isWhitelisted(UUID.fromString(idEntry), "nobody"));
		assertFalse(loaded.isWhitelisted(UUID.randomUUID(), "other"));
		assertTrue(loaded.isBlacklisted(UUID.randomUUID(), "TROLL"));

		// Broken values fall back to safe defaults
		Files.writeString(file, "name=\nport=notanumber\nmaxPlayers=-5\nworld=../../etc/passwd\n");
		ServerConfig fallback = ServerConfig.load(file);
		assertEquals("earthflax Server", fallback.name());
		assertEquals(27015, fallback.port());
		assertEquals(1, fallback.maxPlayers());
		assertEquals("baseplate", fallback.world());
	}

	@Test
	void serverSecretsHashPasswordsAndPersistKeys(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("secrets.properties");
		ServerSecrets secrets = ServerSecrets.loadOrCreate(file);
		assertFalse(secrets.hasPassword());
		assertFalse(secrets.verifyPassword("anything"));
		secrets.setPassword("open sesame");
		assertTrue(secrets.hasPassword());
		assertTrue(secrets.verifyPassword("open sesame"));
		assertFalse(secrets.verifyPassword("wrong"));
		String raw = Files.readString(file);
		assertFalse(raw.contains("open sesame"), "only the hash is stored, never the password");

		ServerSecrets reloaded = ServerSecrets.loadOrCreate(file);
		assertTrue(reloaded.verifyPassword("open sesame"));
		assertEquals(secrets.fingerprint(), reloaded.fingerprint());
		assertArrayEquals(secrets.keyPair().getPublic().getEncoded(), reloaded.keyPair().getPublic().getEncoded());
		reloaded.clearPassword();
		assertFalse(ServerSecrets.loadOrCreate(file).hasPassword());
	}

	@Test
	void projectFilesRoundTrip(@TempDir Path dir) throws Exception {
		WorldData world = WorldTemplates.starter();
		ProjectFile p = ProjectFile.create("My Obby!", "Alex", UUID.randomUUID().toString(), world);
		p.description("Jump and win");
		p.gameMode(GameMode.OBBY.id());
		p.setTags(java.util.List.of("Obby", "fun", "OBBY", "x"));
		p.gameMode("not-a-mode");
		assertEquals("sandbox", p.gameMode());
		p.gameMode("obby");
		Path file = dir.resolve("my-obby.efx");
		p.save(file);

		ProjectFile loaded = ProjectFile.load(file);
		assertEquals("My Obby!", loaded.name());
		assertEquals("Jump and win", loaded.description());
		assertEquals("Alex", loaded.author());
		assertEquals("obby", loaded.gameMode());
		assertEquals(3, loaded.tags().size());
		assertEquals(world.brickCount(), loaded.world().brickCount());
		assertEquals("my-obby", ProjectFile.slugify("My Obby!"));
		assertEquals(1, ProjectFile.list(dir).size());

		Files.writeString(file, "{\"hello\":1}");
		assertThrows(java.io.IOException.class, () -> ProjectFile.load(file));
	}

	@Test
	void socialStoreTracksFriendsAndMeetings(@TempDir Path dir) throws Exception {
		SocialStore store = new SocialStore(dir.resolve("social.json"));
		UUID a = UUID.randomUUID();
		UUID b = UUID.randomUUID();
		store.recordSeen(a, "Alex", "Server 1");
		store.recordSeen(b, "Builder", "Server 1");
		store.recordSeen(a, "Alex", "Server 2");
		store.setFriend(a, true);
		store.save();

		SocialStore loaded = new SocialStore(dir.resolve("social.json")).load();
		assertEquals(1, loaded.friends().size());
		assertEquals("Alex", loaded.friends().get(0).username);
		assertEquals(2, loaded.all().size());
		assertEquals(2, loaded.search("al").size() >= 1 ? 2 : 0);
		assertEquals(a, loaded.all().get(0).uuid(), "most recently seen first");
	}

	@Test
	void pathsResolveWorlds(@TempDir Path dir) throws Exception {
		EarthflaxPaths paths = EarthflaxPaths.of(dir);
		paths.ensureDirectories();
		Path file = WorldTemplates.ensureTemplate(paths, WorldTemplates.BASEPLATE);
		assertTrue(Files.isRegularFile(file));
		assertEquals(file, paths.resolveWorld("baseplate"));
		assertEquals(file, paths.resolveWorld("baseplate.efworld"));
		assertEquals(file, paths.resolveWorld(file.toString()));
	}
}
