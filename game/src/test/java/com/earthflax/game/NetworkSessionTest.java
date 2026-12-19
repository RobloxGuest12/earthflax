package com.earthflax.game;

import com.earthflax.common.identity.PlayerIdentity;
import com.earthflax.common.networking.ServerAddress;
import com.earthflax.common.paths.EarthflaxPaths;
import com.earthflax.common.physics.PlayerPhysics;
import com.earthflax.common.player.PlayerState;
import com.earthflax.common.protocol.Packet;
import com.earthflax.common.server.ServerConfig;
import com.earthflax.common.world.Brick;
import com.earthflax.common.world.Material;
import com.earthflax.common.world.WorldData;
import com.earthflax.networking.GameClient;
import com.earthflax.server.DedicatedServer;
import com.earthflax.server.ServerLog;
import com.earthflax.server.hoster.ServerProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Multiplayer client integration tests: a real DedicatedServer runs in-process
 * on an ephemeral loopback port and NetworkSession connects to it using the
 * same code path as the game client.
 */
class NetworkSessionTest {

	private static final float DT = PlayerPhysics.FIXED_DT;

	static final class Fixture implements AutoCloseable {
		final EarthflaxPaths paths;
		final ServerProfile profile;
		final ServerLog log;
		final DedicatedServer server;

		Fixture(Path dir) throws IOException {
			paths = EarthflaxPaths.of(dir);
			paths.ensureDirectories();
			int port;
			try (ServerSocket s = new ServerSocket(0)) {
				port = s.getLocalPort();
			}
			ServerConfig config = ServerConfig.defaults();
			config.name("Test Server");
			config.description("game tests");
			config.port(port);
			config.lanDiscovery(false);
			config.autoSaveMinutes(60);
			profile = ServerProfile.create(paths.serverProfileDir("game-test"), config);
			log = new ServerLog(dir.resolve("server-test.log"), null);
			server = new DedicatedServer(profile, log);
			server.start();
		}

		ServerAddress address() {
			return ServerAddress.parse("127.0.0.1:" + server.port());
		}

		@Override
		public void close() {
			server.stop();
			log.close();
		}
	}

	static PlayerIdentity identity(String name) {
		return PlayerIdentity.newIdentity(name, Instant.now());
	}

	static boolean pumpUntil(NetworkSession session, BooleanSupplier condition, long timeoutMs) throws InterruptedException {
		long deadline = System.currentTimeMillis() + timeoutMs;
		while (System.currentTimeMillis() < deadline) {
			session.idle(DT);
			if (condition.getAsBoolean()) {
				return true;
			}
			Thread.sleep(10);
		}
		session.idle(DT);
		return condition.getAsBoolean();
	}

	static List<Packet> drainFor(GameClient client, long millis) throws InterruptedException {
		List<Packet> all = new ArrayList<>();
		long deadline = System.currentTimeMillis() + millis;
		while (System.currentTimeMillis() < deadline) {
			all.addAll(client.drain());
			Thread.sleep(10);
		}
		all.addAll(client.drain());
		return all;
	}

	@Test
	void joinsPredictsReconcilesChatsAndBuilds(@TempDir Path dir) throws Exception {
		try (Fixture f = new Fixture(dir)) {
			PlayerIdentity alice = identity("Alice");
			PlayerIdentity bob = identity("Bob");
			NetworkSession a = NetworkSession.connect(f.address(), alice, "", f.paths, 5000);
			try {
				assertTrue(a.status().connected());
				assertEquals(GameSession.Kind.MULTIPLAYER, a.kind());
				assertEquals("Test Server", a.status().serverName());
				assertEquals("Alice", a.localUsername());
				assertEquals("Player", a.status().role());

				assertTrue(pumpUntil(a, () -> a.world() != null && a.players().size() >= 1, 3000), "world + player list arrive");
				assertEquals(f.server.world().brickCount(), a.world().brickCount());
				assertTrue(a.drainEvents().contains("world"));

				// Let the body start at the spawn and settle.
				a.step(DT, 0f, 0f, false);
				for (int i = 0; i < 30; i++) {
					a.step(DT, 0f, 0f, false);
				}
				assertTrue(a.body().onGround, "player stands on the ground before walking");
				float sx = a.body().x;
				float sz = a.body().z;

				// Walk forward for one second of physics (60 fixed steps), paced like a real
				// 60 Hz client loop so the 20 Hz server tick can consume the inputs in step.
				float[] mv = PlayerPhysics.movementInput(true, false, false, false, a.body().yaw);
				for (int i = 0; i < 60; i++) {
					a.step(DT, mv[0], mv[1], false);
					Thread.sleep(16);
				}
				float walked = (float) Math.hypot(a.body().x - sx, a.body().z - sz);
				assertTrue(walked > 5f, "client prediction moves the player, walked " + walked + " studs");

				// Stop and allow the server to acknowledge zero-movement inputs: the
				// reconciled position must then stay put instead of rubber-banding.
				for (int i = 0; i < 30; i++) {
					a.step(DT, 0f, 0f, false);
					Thread.sleep(16);
				}
				float settledX = a.body().x;
				float settledZ = a.body().z;
				for (int i = 0; i < 30; i++) {
					a.idle(DT);
					Thread.sleep(16);
				}
				assertTrue(Math.hypot(a.body().x - settledX, a.body().z - settledZ) < 0.75f,
					"snapshots agree with prediction instead of rubber-banding, drift "
						+ Math.hypot(a.body().x - settledX, a.body().z - settledZ));

				// A second player joins through a raw client so we can observe the server's view.
				GameClient observer = GameClient.connect(f.address(), bob, "", null, 5000);
				try {
					assertTrue(pumpUntil(a, () -> a.players().size() == 2, 3000), "roster contains both players");
					assertTrue(pumpUntil(a, () -> a.remotePlayers().stream()
						.anyMatch(rp -> rp.username().equals("Bob") && rp.visible()), 3000),
						"remote player Bob is tracked with a snapshot position");

					// Server position for Alice, from Bob's snapshots.
					List<Packet> bobInitial = new ArrayList<>();
					PlayerState fromServer = null;
					long deadline = System.currentTimeMillis() + 3000;
					while (System.currentTimeMillis() < deadline && fromServer == null) {
						for (Packet p : observer.drain()) {
							if (p instanceof Packet.Snapshot snap) {
								for (PlayerState ps : snap.players()) {
									if (ps.playerId().equals(alice.playerId())) {
										fromServer = ps;
									}
								}
							} else {
								bobInitial.add(p);
							}
						}
						Thread.sleep(15);
					}
					assertNotNull(fromServer, "observer receives Alice's authoritative position");
					double err = Math.sqrt(Math.pow(fromServer.x() - a.body().x, 2) + Math.pow(fromServer.z() - a.body().z, 2));
					assertTrue(err < 1.25, "client prediction and server position agree, error " + err + " studs");

					// Chat: both players see exactly one copy, attributed to Alice.
					a.sendChat("hello from alice");
					assertTrue(pumpUntil(a, () -> a.chat().stream().anyMatch(c ->
						c.kind() == Packet.ChatMessage.KIND_PLAYER && c.sender().equals("Alice") && c.text().equals("hello from alice")), 3000),
						"own chat line arrives");
					long copies = a.chat().stream().filter(c -> c.text().contains("hello from alice")).count();
					assertEquals(1, copies, "server system echo is collapsed, not duplicated");
					assertTrue(a.drainEvents().contains("chat"), "chat sound event fired");

					List<Packet> bobPackets = drainFor(observer, 300);
					assertTrue(bobPackets.stream().anyMatch(p -> p instanceof Packet.ChatMessage m
						&& m.kind() == Packet.ChatMessage.KIND_PLAYER && m.username().equals("Alice")
						&& m.text().equals("hello from alice")), "Bob receives Alice's chat");
					// A player joining later receives the roster (with Alice on it); existing
					// players such as Alice receive Bob's PlayerJoin (her roster grew to 2).
					assertTrue(bobInitial.stream().anyMatch(p -> p instanceof Packet.PlayerList l
						&& l.players().stream().anyMatch(s -> s.playerId().equals(alice.playerId()))),
						"Bob's initial player list includes Alice");
				} finally {
					observer.close();
				}
				assertTrue(pumpUntil(a, () -> a.players().size() == 1, 3000), "leave is reflected in the roster");

				// Building through the server: place, rotate, delete.
				WorldData w = a.world();
				int before = w.brickCount();
				Brick draft = new Brick(0, 0f, 3f, 20f, 4f, 4f, 4f, 0, 0x2F7FD6, Material.PLASTIC);
				assertTrue(a.placeBrick(draft));
				assertTrue(pumpUntil(a, () -> a.world().brickCount() == before + 1, 3000), "placed brick is broadcast");
				Brick placed = null;
				for (Brick b : a.world().bricks()) {
					if (b.color() == 0x2F7FD6 && b.material() == Material.PLASTIC) {
						placed = b;
					}
				}
				assertNotNull(placed, "placed brick is present with a server-assigned id");
				assertTrue(placed.id() > 0);
				assertTrue(a.updateBrick(placed.withRotation(2)));
				Brick target = placed;
				assertTrue(pumpUntil(a, () -> a.world().brick(target.id()) != null && a.world().brick(target.id()).rotation() == 2, 3000),
					"rotation is broadcast");
				assertTrue(a.deleteBrick(placed.id()));
				assertTrue(pumpUntil(a, () -> a.world().brick(target.id()) == null, 3000), "delete is broadcast");
				assertEquals(before, a.world().brickCount());
			} finally {
				a.close();
			}

			// After disconnecting, a fresh session reconnects and sees the saved server world.
			NetworkSession again = NetworkSession.connect(f.address(), alice, "", f.paths, 5000);
			try {
				assertTrue(pumpUntil(again, () -> again.world() != null, 3000), "reconnect receives the world");
				assertEquals(f.server.world().brickCount(), again.world().brickCount());
			} finally {
				again.close();
			}
		}
	}

	@Test
	void reportsDisconnectWhenServerStops(@TempDir Path dir) throws Exception {
		Fixture f = new Fixture(dir);
		NetworkSession a = NetworkSession.connect(f.address(), identity("Carol"), "", f.paths, 5000);
		try {
			assertTrue(pumpUntil(a, () -> a.world() != null, 3000));
			assertTrue(a.status().connected());
			f.server.stop();
			f.log.close();
			long deadline = System.currentTimeMillis() + 4000;
			boolean stopped = false;
			while (System.currentTimeMillis() < deadline) {
				a.idle(DT);
				if (!a.status().connected()) {
					stopped = true;
					break;
				}
				Thread.sleep(15);
			}
			assertTrue(stopped, "session notices the server stopped");
			assertFalse(a.status().connected());
			GameSession.Status st = a.status();
			assertFalse(st.disconnectReason() == null || st.disconnectReason().isBlank(),
				"disconnect reason is reported: " + st + " chat=" + a.chat());
			assertTrue(a.drainEvents().contains("disconnect"), "disconnect event queued");
			// Idle after disconnect must be safe.
			a.idle(DT);
			assertFalse(a.canBuild());
			assertFalse(a.placeBrick(new Brick(0, 0, 1, 0, 2, 2, 2, 0, 0xFFFFFF, Material.PLASTIC)));
		} finally {
			a.close();
		}
	}
}
