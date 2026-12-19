package com.earthflax.server;

import com.earthflax.common.identity.PlayerIdentity;
import com.earthflax.common.networking.ServerAddress;
import com.earthflax.common.paths.EarthflaxPaths;
import com.earthflax.common.player.PlayerState;
import com.earthflax.common.player.PlayerSummary;
import com.earthflax.common.player.ServerRole;
import com.earthflax.common.protocol.Packet;
import com.earthflax.common.protocol.PacketCodec;
import com.earthflax.common.protocol.Protocol;
import com.earthflax.common.security.CredentialStore;
import com.earthflax.common.server.ServerConfig;
import com.earthflax.common.world.Brick;
import com.earthflax.common.world.Material;
import com.earthflax.networking.GameClient;
import com.earthflax.networking.ServerPinger;
import com.earthflax.networking.ServerStatus;
import com.earthflax.server.hoster.ServerManager;
import com.earthflax.server.hoster.ServerProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

class ServerIntegrationTest {

	/** A running dedicated server backed by a temp directory. */
	static final class Fixture implements AutoCloseable {
		final EarthflaxPaths paths;
		final ServerProfile profile;
		final ServerLog log;
		final DedicatedServer server;
		final int port;
		final CredentialStore credentials;

		Fixture(Path dir, Consumer<ServerConfig> customizer) throws IOException {
			paths = EarthflaxPaths.of(dir);
			paths.ensureDirectories();
			port = freePort();
			ServerConfig config = ServerConfig.defaults();
			config.name("Test Server");
			config.description("integration test");
			config.port(port);
			config.lanDiscovery(false);
			config.autoSaveMinutes(60);
			if (customizer != null) {
				customizer.accept(config);
			}
			profile = ServerProfile.create(paths.serverProfileDir("test"), config);
			log = new ServerLog(dir.resolve("test.log"), null);
			server = new DedicatedServer(profile, log);
			server.start();
			assertEquals(port, server.port(), "server must bind the configured port");
			credentials = new CredentialStore(paths.credentialsFile());
		}

		ServerAddress address() {
			return ServerAddress.parse("127.0.0.1:" + port);
		}

		TestClient join(PlayerIdentity identity) throws IOException {
			return TestClient.connect(port, identity, "", credentials);
		}

		@Override
		public void close() {
			server.stop();
			log.close();
		}
	}

	static int freePort() throws IOException {
		try (ServerSocket s = new ServerSocket(0)) {
			return s.getLocalPort();
		}
	}

	static PlayerIdentity identity(String name) {
		return PlayerIdentity.newIdentity(name, Instant.now());
	}

	static boolean waitUntil(Predicate<Void> condition, long timeoutMs) throws InterruptedException {
		long deadline = System.currentTimeMillis() + timeoutMs;
		while (System.currentTimeMillis() < deadline) {
			if (condition.test(null)) {
				return true;
			}
			Thread.sleep(25);
		}
		return condition.test(null);
	}

	// ------------------------------------------------------------------

	@Test
	void pingerReportsLiveStatus(@TempDir Path dir) throws Exception {
		try (Fixture f = new Fixture(dir, c -> c.maxPlayers(12))) {
			ServerStatus status = ServerPinger.ping(f.address(), 3000, "test");
			assertTrue(status.online());
			assertEquals("Test Server", status.name());
			assertEquals("integration test", status.description());
			assertEquals(0, status.players());
			assertEquals(12, status.maxPlayers());
			assertEquals("sandbox", status.gameMode());
			assertEquals(Protocol.SERVER_SOFTWARE, status.serverVersion());
			assertFalse(status.passwordRequired());
			assertFalse(status.whitelistOnly());
			assertTrue(status.pingMs() >= 0);
			assertTrue(status.uptimeSeconds() >= 0);

			PlayerIdentity alice = identity("Alice");
			try (TestClient a = f.join(alice)) {
				assertNotNull(a.await(Packet.HelloOk.class, 2000));
				ServerStatus withPlayer = ServerPinger.ping(f.address(), 3000, "test");
				assertEquals(1, withPlayer.players());
			}
		}
	}

	@Test
	void handshakeDeliversWorldPlayersAndGameState(@TempDir Path dir) throws Exception {
		try (Fixture f = new Fixture(dir, null)) {
			PlayerIdentity alice = identity("Alice");
			PlayerIdentity bob = identity("Bob");
			try (TestClient a = f.join(alice)) {
				Packet.HelloOk hello = a.await(Packet.HelloOk.class, 2000);
				assertNotNull(hello);
				assertEquals(alice.playerId(), hello.playerId());
				assertEquals("Test Server", hello.serverName());
				assertEquals("baseplate", hello.worldName());
				assertEquals(128, hello.worldSize());
				assertEquals(ServerRole.PLAYER, hello.role());
				assertEquals(Protocol.TICK_RATE, hello.tickRate());
				assertEquals(f.profile.secrets().fingerprint(), hello.serverFingerprint());

				Packet.WorldDataPacket world = a.await(Packet.WorldDataPacket.class, 2000);
				assertNotNull(world);
				assertTrue(world.worldJson().contains("\"format\":\"efworld\""));
				Packet.PlayerList list = a.await(Packet.PlayerList.class, 2000);
				assertNotNull(list);
				assertEquals(1, list.players().size());
				assertEquals("Alice", list.players().get(0).username());
				Packet.GameState state = a.await(Packet.GameState.class, 2000);
				assertNotNull(state);
				assertTrue(state.json().contains("baseplate") || state.json().contains("sandbox"));

				try (TestClient b = f.join(bob)) {
					assertNotNull(b.await(Packet.HelloOk.class, 2000));
					Packet.PlayerJoin join = a.await(Packet.PlayerJoin.class, p -> p.player().username().equals("Bob"), 3000);
					assertNotNull(join, "existing player is told about the new arrival");
					assertEquals(bob.playerId(), join.player().playerId());

					Packet.PlayerList bobList = b.await(Packet.PlayerList.class, l -> l.players().size() == 2, 2000);
					assertNotNull(bobList);
					Packet.Snapshot snap = b.await(Packet.Snapshot.class, s -> s.players().size() == 2, 2000);
					assertNotNull(snap, "snapshots include every player");
					assertTrue(snap.players().stream().anyMatch(p -> p.playerId().equals(alice.playerId())));
				}

				Packet.PlayerLeave leave = a.await(Packet.PlayerLeave.class, p -> p.playerId().equals(bob.playerId()), 3000);
				assertNotNull(leave, "existing player is told when someone leaves");
				assertEquals("Bob", leave.username());
			}
		}
	}

	@Test
	void chatMovementAndBuildingAreSynced(@TempDir Path dir) throws Exception {
		try (Fixture f = new Fixture(dir, null)) {
			PlayerIdentity alice = identity("Alice");
			PlayerIdentity bob = identity("Bob");
			try (TestClient a = f.join(alice); TestClient b = f.join(bob)) {
				assertNotNull(a.await(Packet.HelloOk.class, 2000));
				assertNotNull(b.await(Packet.HelloOk.class, 2000));
				assertNotNull(a.await(Packet.PlayerJoin.class, 3000));

				// Chat from Alice reaches Bob with her username and Player ID.
				assertTrue(a.send(new Packet.Chat("hello from alice")));
				Packet.ChatMessage chat = b.await(Packet.ChatMessage.class,
					m -> m.kind() == Packet.ChatMessage.KIND_PLAYER && m.text().equals("hello from alice"), 3000);
				assertNotNull(chat);
				assertEquals(alice.playerId(), chat.sender());
				assertEquals("Alice", chat.username());

				// Movement: hold "forward" for a while; the authoritative snapshot must show it.
				for (int seq = 1; seq <= 16; seq++) {
					assertTrue(a.send(new Packet.Input(seq, 0f, -1f, false, 0f, 0f)));
					Thread.sleep(30);
				}
				assertTrue(a.send(new Packet.Input(17, 0f, 0f, false, 0f, 0f)));
				Packet.Snapshot moved = b.await(Packet.Snapshot.class, s -> {
					PlayerState state = s.players().stream().filter(p -> p.playerId().equals(alice.playerId())).findFirst().orElse(null);
					return state != null && state.z() < -2f;
				}, 4000);
				assertNotNull(moved, "Alice's authoritative position moved toward -Z");
				// Snapshots addressed to Alice acknowledge her own latest processed input sequence.
				Packet.Snapshot acked = a.await(Packet.Snapshot.class, s -> s.ackSeq() >= 17, 4000);
				assertNotNull(acked, "server acknowledges Alice's input sequence numbers");
				PlayerState aliceState = moved.players().stream().filter(p -> p.playerId().equals(alice.playerId())).findFirst().orElseThrow();
				assertEquals(0f, aliceState.y(), 0.2f, "Alice stays on the baseplate");

				// Building: placed brick is broadcast and gets a server-assigned id.
				Brick draft = new Brick(0, 4f, 1f, 4f, 2f, 2f, 2f, 0, 0xCC3333, Material.PLASTIC);
				assertTrue(a.send(new Packet.PlaceBrick(draft)));
				Packet.BrickAdded added = b.await(Packet.BrickAdded.class, 3000);
				assertNotNull(added, "Bob sees the new brick");
				int id = added.brick().id();
				assertTrue(id >= 1);
				assertEquals(0xCC3333, added.brick().color());
				assertEquals(id, f.server.worldSnapshot().brick(id).id());

				// Update from Bob reaches Alice.
				Brick recolored = added.brick().withColor(0x33CC55).withPosition(5f, 2f, 5f);
				assertTrue(b.send(new Packet.UpdateBrick(recolored)));
				Packet.BrickUpdated updated = a.await(Packet.BrickUpdated.class, u -> u.brick().id() == id, 3000);
				assertNotNull(updated);
				assertEquals(0x33CC55, updated.brick().color());
				assertEquals(5f, f.server.worldSnapshot().brick(id).x());

				// Delete from Alice reaches Bob.
				assertTrue(a.send(new Packet.DeleteBrick(id)));
				Packet.BrickRemoved removed = b.await(Packet.BrickRemoved.class, r -> r.brickId() == id, 3000);
				assertNotNull(removed);
				assertNull(f.server.worldSnapshot().brick(id));
				assertEquals(0, f.server.worldSnapshot().brickCount());

				// Server-side input validation: invalid bricks / out-of-range edits are rejected.
				assertTrue(a.send(new Packet.PlaceBrick(new Brick(0, 999999f, 1f, 0f, 2f, 2f, 2f, 0, 0xFFFFFF, Material.PLASTIC))));
				Packet.Error error = a.await(Packet.Error.class, 3000);
				assertNotNull(error, "invalid brick is rejected with an error");
				assertEquals(0, f.server.worldSnapshot().brickCount());

				// Deleting a missing brick is harmless and not broadcast.
				assertTrue(a.send(new Packet.DeleteBrick(4242)));
				// Respawn puts the player back at the spawn point.
				assertTrue(a.send(new Packet.Respawn()));
				Packet.Snapshot respawned = b.await(Packet.Snapshot.class, s -> {
					PlayerState state = s.players().stream().filter(p -> p.playerId().equals(alice.playerId())).findFirst().orElse(null);
					return state != null && Math.abs(state.z()) < 0.5f && Math.abs(state.x()) < 0.5f;
				}, 3000);
				assertNotNull(respawned, "respawn teleports Alice back to spawn");
			}
			assertTrue(waitUntil(v -> f.server.onlinePlayers().isEmpty(), 2000), "players are removed on disconnect");
		}
		// World changes are saved when the server stops.
		WorldDataAssertions.assertSavedWorldIsReadable(dir.resolve("servers").resolve("config").resolve("test"));
	}

	static final class WorldDataAssertions {
		static void assertSavedWorldIsReadable(Path profileDir) throws IOException {
			Path world = profileDir.resolve("worlds").resolve("baseplate.efworld");
			assertTrue(Files.isRegularFile(world), "world file should be saved on stop: " + world);
			assertTrue(Files.size(world) > 10);
		}
	}

	@Test
	void passwordWhitelistCapacityAndNameRules(@TempDir Path dir) throws Exception {
		PlayerIdentity alice = identity("Alice");
		PlayerIdentity bob = identity("Bob");
		PlayerIdentity cara = identity("CaraR");
		PlayerIdentity dana = identity("DanaR");
		PlayerIdentity fakeAlice = identity("Alice");
		try (Fixture f = new Fixture(dir, c -> {
			c.maxPlayers(2);
			c.passwordRequired(true);
			c.addWhitelistEntry(alice.playerId().toString());
			c.addWhitelistEntry("Alice"); // lets the fake Alice reach the name-taken check
			c.addWhitelistEntry("CaraR");
			c.addWhitelistEntry(dana.playerId().toString());
		})) {
			f.profile.secrets().setPassword("open-sesame");
			try {
				TestClient.connect(f.port, alice, "wrong", null);
				fail("wrong password is rejected");
			} catch (GameClient.ServerRejectException e) {
				assertEquals(Protocol.REJECT_PASSWORD, e.code());
			}
			// Correct password but not on the whitelist.
			try {
				TestClient.connect(f.port, bob, "open-sesame", null);
				fail("non-whitelisted player should be rejected");
			} catch (GameClient.ServerRejectException e) {
				assertEquals(Protocol.REJECT_WHITELIST, e.code());
			}

			try (TestClient a = TestClient.connect(f.port, alice, "open-sesame", null)) {
				assertNotNull(a.await(Packet.HelloOk.class, 2000));

				// A different Player ID using Alice's username is refused.
				try {
					TestClient.connect(f.port, fakeAlice, "open-sesame", null);
					fail("duplicate username should be rejected");
				} catch (GameClient.ServerRejectException e) {
					assertEquals(Protocol.REJECT_NAME_TAKEN, e.code());
				}
			}
			assertTrue(waitUntil(v -> f.server.onlinePlayers().isEmpty(), 3000));
			try (TestClient a = TestClient.connect(f.port, alice, "open-sesame", null);
				 TestClient c = TestClient.connect(f.port, cara, "open-sesame", null)) {
				assertNotNull(a.await(Packet.HelloOk.class, 2000));
				assertNotNull(c.await(Packet.HelloOk.class, 2000));

				// Server is full (2/2) even though Dana is whitelisted.
				try {
					TestClient.connect(f.port, dana, "open-sesame", null);
					fail("full server should reject");
				} catch (GameClient.ServerRejectException e) {
					assertEquals(Protocol.REJECT_FULL, e.code());
				}
				// A client with the wrong protocol version is refused.
				try (Socket raw = new Socket("127.0.0.1", f.port)) {
					OutputStream out = raw.getOutputStream();
					PacketCodec.writeFrame(out, new Packet.Hello(dana.playerId(), "DanaR", "open-sesame",
						dana.avatar(), "", "0.0.1-old"));
					out.flush();
					Packet reply = PacketCodec.readFrame(raw.getInputStream());
					assertInstanceOf(Packet.HelloReject.class, reply);
					assertEquals(Protocol.REJECT_VERSION, ((Packet.HelloReject) reply).code());
				}
			}

			// After a slot frees up, Dana can join with the right password.
			assertTrue(waitUntil(v -> f.server.onlinePlayers().isEmpty(), 3000));
			try (TestClient d = TestClient.connect(f.port, dana, "open-sesame", null)) {
				assertNotNull(d.await(Packet.HelloOk.class, 2000));
			}
		}
	}

	@Test
	void moderationRolesMuteKickBanAndTrust(@TempDir Path dir) throws Exception {
		PlayerIdentity alice = identity("Alice");
		PlayerIdentity bob = identity("Bob");
		try (Fixture f = new Fixture(dir, null)) {
			int port = f.port;
			try (TestClient a = f.join(alice); TestClient b = f.join(bob)) {
				assertNotNull(a.await(Packet.HelloOk.class, 2000));
				assertNotNull(b.await(Packet.HelloOk.class, 2000));
				assertNotNull(a.await(Packet.PlayerJoin.class, 3000));

				// A normal player cannot kick anyone.
				assertTrue(a.send(new Packet.Chat("/kick Bob")));
				Packet.ChatMessage denied = a.await(Packet.ChatMessage.class,
					m -> m.kind() == Packet.ChatMessage.KIND_MODERATION && m.text().contains("permission to kick"), 3000);
				assertNotNull(denied, "plain players lack moderation permissions");
				assertTrue(b.client.isConnected());

				// The console (Owner) promotes Alice to Administrator.
				f.server.handleConsoleCommand("op Alice");
				Packet.RoleChanged promoted = a.await(Packet.RoleChanged.class, r -> r.playerId().equals(alice.playerId()), 3000);
				assertNotNull(promoted);
				assertEquals(ServerRole.ADMINISTRATOR, promoted.role());
				assertNotNull(b.await(Packet.RoleChanged.class, r -> r.playerId().equals(alice.playerId()), 3000));

				// An Administrator cannot create another Administrator (strict outranking).
				assertTrue(a.send(new Packet.Chat("/op Bob")));
				Packet.ChatMessage cannotAssign = a.await(Packet.ChatMessage.class,
					m -> m.text().contains("cannot assign"), 3000);
				assertNotNull(cannotAssign);

				// Mute blocks Bob's chat; unmute restores it.
				assertTrue(a.send(new Packet.Chat("/mute Bob")));
				assertNotNull(b.await(Packet.ChatMessage.class, m -> m.text().contains("been muted"), 3000));
				assertTrue(b.send(new Packet.Chat("am I muted?")));
				assertNotNull(b.await(Packet.ChatMessage.class, m -> m.text().contains("You are muted"), 3000));
				Thread.sleep(500); // respect chat cooldown for the next message
				assertTrue(a.send(new Packet.Chat("/unmute Bob")));
				assertNotNull(b.await(Packet.ChatMessage.class, m -> m.text().contains("been unmuted"), 3000));
				assertTrue(b.send(new Packet.Chat("I can talk again")));
				assertNotNull(a.await(Packet.ChatMessage.class,
					m -> m.kind() == Packet.ChatMessage.KIND_PLAYER && m.username().equals("Bob") && m.text().equals("I can talk again"), 3000));

				// Kick removes Bob; his client sees the reason.
				assertTrue(a.send(new Packet.Chat("/kick Bob bye now")));
				Packet.Kicked kicked = b.await(Packet.Kicked.class, 3000);
				assertNotNull(kicked);
				assertEquals("bye now", kicked.reason());
				assertTrue(waitUntil(v -> !b.client.isConnected(), 3000));
				assertTrue(waitUntil(v -> f.server.onlinePlayers().size() == 1, 3000));
			}

			// Bob rejoins; Alice is promoted again by the console and bans him by name.
			// Roles apply to a session, so the operator re-grants Administrator after a reconnect.
			assertTrue(waitUntil(v -> f.server.onlinePlayers().isEmpty(), 3000));
			try (TestClient a = f.join(alice); TestClient b = f.join(bob)) {
				assertNotNull(a.await(Packet.HelloOk.class, 2000));
				assertNotNull(b.await(Packet.HelloOk.class, 2000));
				f.server.handleConsoleCommand("op Alice");
				assertNotNull(a.await(Packet.Snapshot.class, s -> s.players().size() == 2, 2000));
				assertTrue(waitUntil(v -> f.server.onlinePlayers().stream().anyMatch(p -> p.username().equals("Alice") && p.role() == ServerRole.ADMINISTRATOR), 3000));
				assertTrue(a.send(new Packet.Chat("/ban Bob griefing")));
				Packet.Kicked banned = b.await(Packet.Kicked.class, 3000);
				assertNotNull(banned);
				assertTrue(banned.reason().contains("Banned"));
				assertTrue(waitUntil(v -> !b.client.isConnected(), 3000));
				Thread.sleep(150);
				try {
					f.join(bob);
					fail("banned player must not rejoin");
				} catch (GameClient.ServerRejectException e) {
					assertEquals(Protocol.REJECT_BANNED, e.code());
					assertTrue(e.getMessage().contains("griefing"));
				}
				assertTrue(Files.isRegularFile(f.profile.dir().resolve("bans.json")));

				// Console lifts the ban.
				f.server.handleConsoleCommand("unban " + bob.playerId());
				assertTrue(waitUntil(v -> f.profile.bans().activeBan(bob.playerId(), System.currentTimeMillis()) == null, 3000));

				// Trust: after Bob rejoins, Alice grants him a signed credential; he stores it.
				try (TestClient bobBack = f.join(bob)) {
					assertNotNull(bobBack.await(Packet.HelloOk.class, 2000));
					assertTrue(waitUntil(v -> f.server.onlinePlayers().size() == 2, 3000));
					assertTrue(a.send(new Packet.Chat("/trust Bob")));
					Packet.Credential credential = bobBack.await(Packet.Credential.class, 3000);
					assertNotNull(credential, "trusted player receives a signed credential");
					assertTrue(credential.token().startsWith("efxc1."));
					Packet.PlayerTrusted trusted = a.await(Packet.PlayerTrusted.class, p -> p.playerId().equals(bob.playerId()), 3000);
					assertNotNull(trusted);
					assertTrue(trusted.trusted());
					f.credentials.put(f.server.profile().secrets().fingerprint(), credential.token(), "Test Server");
					f.credentials.save();
				}
			}
			assertTrue(waitUntil(v -> f.server.onlinePlayers().isEmpty(), 3000));

			// Reconnect with the stored credential: the server verifies it and marks Bob trusted.
			try (TestClient b = f.join(bob)) {
				Packet.HelloOk hello = b.await(Packet.HelloOk.class, 2000);
				assertNotNull(hello);
				Packet.PlayerTrusted verified = b.await(Packet.PlayerTrusted.class,
					p -> p.playerId().equals(bob.playerId()) && p.trusted(), 3000);
				assertNotNull(verified, "credential is accepted on reconnect");
				assertNotNull(b.await(Packet.ChatMessage.class, m -> m.text().contains("verified, trusted identity"), 3000));
				Packet.PlayerList list = b.await(Packet.PlayerList.class, 3000);
				assertNotNull(list);
				// player list is sent at join, before the credential is processed; look at live state instead
				assertTrue(waitUntil(v -> f.server.onlinePlayers().stream().anyMatch(p -> p.username().equals("Bob") && p.trusted()), 3000));
			}
			assertTrue(waitUntil(v -> f.server.onlinePlayers().isEmpty(), 3000));

			// After untrust, the old credential no longer grants trusted status.
			f.server.handleConsoleCommand("untrust " + bob.playerId());
			assertTrue(waitUntil(v -> !f.profile.trusted().contains(bob.playerId()), 3000));
			try (TestClient b = f.join(bob)) {
				assertNotNull(b.await(Packet.HelloOk.class, 2000));
				Thread.sleep(400);
				b.pump();
				assertFalse(b.received.stream().anyMatch(p -> p instanceof Packet.PlayerTrusted pt && pt.trusted()),
					"revoked trust must not be re-granted by an old credential");
				assertTrue(f.server.onlinePlayers().stream().noneMatch(p -> p.username().equals("Bob") && p.trusted()));
			}
		}
	}

	@Test
	void malformedPacketsOnlyDropThatConnection(@TempDir Path dir) throws Exception {
		try (Fixture f = new Fixture(dir, null)) {
			// Garbage bytes: wrong magic.
			try (Socket bad = new Socket("127.0.0.1", f.port)) {
				bad.setSoTimeout(3000);
				OutputStream out = bad.getOutputStream();
				out.write(new byte[] {1, 2, 3, 4, 0, 0, 0, 5, 1, 2, 3, 4, 5});
				out.flush();
				// The server closes the connection: reading returns -1 or throws SocketException.
				int r;
				try {
					r = bad.getInputStream().read();
				} catch (IOException e) {
					r = -1;
				}
				assertEquals(-1, r, "connection is closed by the server");
			}
			// Oversized declared frame length.
			try (Socket bad = new Socket("127.0.0.1", f.port)) {
				bad.setSoTimeout(3000);
				OutputStream out = bad.getOutputStream();
				out.write(new byte[] {0x45, 0x46, 0x58, 0x31, 0x7F, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF});
				out.flush();
				try {
					bad.getInputStream().read();
				} catch (IOException ignored) {
					// reset is fine
				}
			}
			// A packet that arrives before HELLO is refused politely.
			try (Socket raw = new Socket("127.0.0.1", f.port)) {
				raw.setSoTimeout(3000);
				PacketCodec.writeFrame(raw.getOutputStream(), new Packet.Chat("early"));
				Packet reply = PacketCodec.readFrame(raw.getInputStream());
				assertInstanceOf(Packet.HelloReject.class, reply);
			}
			// The server is still healthy for real players.
			ServerStatus status = ServerPinger.ping(f.address(), 3000, "test");
			assertTrue(status.online());
			assertNotNull(f.server.world());
			try (TestClient a = f.join(identity("Survivor"))) {
				assertNotNull(a.await(Packet.HelloOk.class, 2000));
			}
		}
	}

	@Test
	void timeOfDayAndAllowBuildCommands(@TempDir Path dir) throws Exception {
		PlayerIdentity alice = identity("Alice");
		PlayerIdentity bob = identity("Bob");
		try (Fixture f = new Fixture(dir, null)) {
			try (TestClient a = f.join(alice); TestClient b = f.join(bob)) {
				assertNotNull(a.await(Packet.HelloOk.class, 2000));
				assertNotNull(b.await(Packet.HelloOk.class, 2000));
				f.server.handleConsoleCommand("time 22.5");
				Packet.GameState state = a.await(Packet.GameState.class, g -> g.json().contains("22.5"), 3000);
				assertNotNull(state, "time command updates clients");
				assertEquals(22.5f, f.server.world().timeOfDay(), 1e-4);

				f.server.handleConsoleCommand("allowbuild off");
				assertTrue(waitUntil(v -> !f.profile.config().allowBuild(), 3000));
				assertTrue(a.send(new Packet.PlaceBrick(new Brick(0, 2f, 1f, 2f, 2f, 2f, 2f, 0, 0xFFFFFF, Material.PLASTIC))));
				Packet.Error error = a.await(Packet.Error.class, e -> e.message().contains("Building is disabled"), 3000);
				assertNotNull(error);
				assertEquals(0, f.server.worldSnapshot().brickCount());

				// A normal player cannot toggle building.
				f.server.handleConsoleCommand("allowbuild on");
				assertTrue(waitUntil(v -> f.profile.config().allowBuild(), 3000));
				assertTrue(b.send(new Packet.Chat("/allowbuild off")));
				Packet.ChatMessage denied = b.await(Packet.ChatMessage.class, m -> m.text().contains("permission to change build"), 3000);
				assertNotNull(denied);
				assertTrue(f.profile.config().allowBuild());

				// World is saved on demand and clients are told.
				f.server.handleConsoleCommand("save");
				Packet.WorldSaved saved = a.await(Packet.WorldSaved.class, 3000);
				assertNotNull(saved);
				assertTrue(saved.timeMs() > 0);

				// Report is acknowledged and forwarded to moderators only (nobody here is one).
				assertTrue(a.send(new Packet.Report("Bob", "standing on my bricks")));
				Packet.ChatMessage reportAck = a.await(Packet.ChatMessage.class, m -> m.text().contains("report has been sent"), 3000);
				assertNotNull(reportAck);
			}
		}
	}

	@Test
	void serverManagerCreatesStartsStopsAndDeletesProfiles(@TempDir Path dir) throws Exception {
		EarthflaxPaths paths = EarthflaxPaths.of(dir);
		paths.ensureDirectories();
		ServerManager manager = new ServerManager(paths);
		try {
			assertTrue(manager.profiles().isEmpty());
			ServerProfile p1 = manager.create("My Fun Server!");
			assertEquals("my-fun-server", p1.id());
			assertEquals("My Fun Server!", p1.config().name());
			assertEquals(27015, p1.config().port());
			ServerProfile p2 = manager.create("My Fun Server!");
			assertEquals("my-fun-server-2", p2.id());
			assertEquals(27016, p2.config().port());
			assertEquals(2, manager.profiles().size());

			// Configure p1 to an ephemeral port and disable LAN noise.
			int port = freePort();
			p1.config().port(port);
			p1.config().lanDiscovery(false);
			p1.config().maxPlayers(8);
			p1.config().motd("Hello hoster");
			p1.saveConfig();
			assertEquals(port, manager.profile(p1.id()).config().port());
			assertEquals("Hello hoster", manager.profile(p1.id()).config().motd());

			// Select the obby template and start.
			manager.selectWorld(p1.id(), "starter");
			assertEquals("starter", manager.profile(p1.id()).config().world());
			DedicatedServer server = manager.start(p1.id());
			assertTrue(manager.isRunning(p1.id()));
			assertSame(server, manager.server(p1.id()));
			assertTrue(manager.start(p1.id()) == server, "starting a running server returns the live one");
			assertEquals("starter", server.world().name());

			ServerStatus status = manager.status(p1.id());
			assertNotNull(status);
			assertTrue(status.online());
			assertEquals(8, status.maxPlayers());
			assertEquals(port, Integer.parseInt(status.address().substring(status.address().lastIndexOf(':') + 1)));
			assertFalse(manager.status(p2.id()).online());

			// A real client can join a managed server.
			try (TestClient a = TestClient.connect(port, identity("Guesty"))) {
				assertNotNull(a.await(Packet.HelloOk.class, 2000));
				assertTrue(waitUntil(v -> manager.status(p1.id()).players() == 1, 2000));
				assertEquals(1, manager.onlinePlayers(p1.id()).size());
				manager.command(p1.id(), "say welcome from the hoster");
				Packet.ChatMessage msg = a.await(Packet.ChatMessage.class, m -> m.text().contains("welcome from the hoster"), 3000);
				assertNotNull(msg);
			}
			assertTrue(waitUntil(v -> manager.status(p1.id()).players() == 0, 3000));

			// Logs are captured in the log file.
			assertFalse(manager.recentLogs(p1.id(), 50).isEmpty());
			assertTrue(manager.recentLogs(p1.id(), 50).stream().anyMatch(l -> l.contains("started on port " + port)));

			// Restart saves and reloads.
			manager.restart(p1.id());
			assertTrue(manager.isRunning(p1.id()));
			assertTrue(Files.isRegularFile(manager.profile(p1.id()).worldFile()));

			// Stop, then select a custom world from the user's worlds folder.
			manager.stop(p1.id());
			assertFalse(manager.isRunning(p1.id()));
			EarthflaxPaths userPaths = paths;
			Path custom = userPaths.worldFile("my-world");
			com.earthflax.common.world.WorldData customWorld = com.earthflax.common.world.WorldTemplates.showcase();
			customWorld.name("my-world");
			com.earthflax.common.world.WorldIO.save(custom, customWorld);
			manager.selectWorld(p1.id(), "my-world");
			assertEquals("my-world", manager.profile(p1.id()).config().world());
			DedicatedServer customServer = manager.start(p1.id());
			assertEquals(customWorld.brickCount(), customServer.world().brickCount());
			assertEquals("my-world", customServer.world().name());

			// Delete stops the running server and removes all its files.
			Path p1Dir = manager.profile(p1.id()).dir();
			assertTrue(manager.delete(p1.id()));
			assertFalse(manager.isRunning(p1.id()));
			assertFalse(Files.exists(p1Dir));
			assertNull(manager.profile(p1.id()));
			assertEquals(1, manager.profiles().size());
			assertFalse(manager.delete("does-not-exist"));
			assertFalse(manager.delete("../escape"));
		} finally {
			manager.close();
		}
	}

	@Test
	void savedWorldSurvivesRestart(@TempDir Path dir) throws Exception {
		PlayerIdentity alice = identity("Alice");
		int port;
		try (Fixture f = new Fixture(dir, null)) {
			port = f.port;
			try (TestClient a = f.join(alice)) {
				assertNotNull(a.await(Packet.HelloOk.class, 2000));
				assertTrue(a.send(new Packet.PlaceBrick(new Brick(0, 3f, 1f, 3f, 2f, 2f, 2f, 0, 0x112233, Material.WOOD))));
				assertNotNull(a.await(Packet.BrickAdded.class, 3000));
			}
			assertTrue(waitUntil(v -> f.server.onlinePlayers().isEmpty(), 3000));
			f.server.stop();
			// while stopped, the saved file must contain the brick
			com.earthflax.common.world.WorldData disk = com.earthflax.common.world.WorldIO.load(f.profile.worldFile());
			assertEquals(1, disk.brickCount());
			assertEquals(0x112233, disk.bricks().iterator().next().color());
		}
		// Reopen the same profile directory on a fresh port: brick is still there.
		ServerConfig config = ServerConfig.load(dir.resolve("servers/config/test/server.properties"));
		int newPort = freePort();
		config.port(newPort);
		config.save(dir.resolve("servers/config/test/server.properties"));
		ServerProfile profile = ServerProfile.load(dir.resolve("servers/config/test"));
		try (ServerLog log = new ServerLog(dir.resolve("second.log"), null)) {
			DedicatedServer second = new DedicatedServer(profile, log);
			second.start();
			try (TestClient a = TestClient.connect(newPort, identity("Alice2"), "", null)) {
				assertNotNull(a.await(Packet.HelloOk.class, 2000));
				Packet.WorldDataPacket world = a.await(Packet.WorldDataPacket.class, 2000);
				assertNotNull(world);
				assertEquals(1, second.world().brickCount());
				assertEquals(0x112233, second.world().bricks().iterator().next().color());
			}
			second.stop();
		}
	}
}
