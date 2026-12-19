package com.earthflax.game;

import com.earthflax.common.identity.PlayerIdentity;
import com.earthflax.common.paths.EarthflaxPaths;
import com.earthflax.common.physics.PlayerPhysics;
import com.earthflax.common.world.Brick;
import com.earthflax.common.world.Checkpoint;
import com.earthflax.common.world.Material;
import com.earthflax.common.world.WorldData;
import com.earthflax.common.world.WorldIO;
import com.earthflax.common.world.WorldTemplates;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Pure gameplay tests that need neither OpenGL nor sockets. */
class GameLogicTest {

	private static final float DT = PlayerPhysics.FIXED_DT;

	@Test
	void paletteAndShapesAreSane() {
		assertEquals(BuildTools.PALETTE.length, BuildTools.PALETTE_NAMES.length);
		assertTrue(BuildTools.SHAPES.size() >= 4);
		for (BuildTools.Shape s : BuildTools.SHAPES) {
			assertTrue(s.sx() >= Brick.MIN_SIZE && s.sy() >= Brick.MIN_SIZE && s.sz() >= Brick.MIN_SIZE, s.name());
		}
		assertEquals(0, BuildTools.paletteName(0).compareTo("Brick Red"));
		assertEquals(BuildTools.PALETTE[0], BuildTools.paletteColor(0));
		assertEquals(BuildTools.PALETTE[0], BuildTools.paletteColor(BuildTools.PALETTE.length));
		assertEquals(4f, BuildTools.snap(3.6f, 1f), 0.001f);
		assertEquals(0.5f, BuildTools.snap(0.6f, 0.5f), 0.001f);
	}

	@Test
	void raycastFindsGroundBricksAndNearestHit() {
		WorldData w = new WorldData("Ray", 64);
		// Straight down onto the empty baseplate.
		Raycast.Hit ground = Raycast.cast(w, 0f, 20f, 10f, 0f, -1f, 0f, 100f);
		assertNotNull(ground);
		assertFalse(ground.isBrick());
		assertEquals(0f, ground.y(), 0.01f);
		assertEquals(0f, ground.x(), 0.01f);
		assertEquals(10f, ground.z(), 0.01f);
		assertEquals(1f, ground.ny(), 0.001f);
		assertEquals(20f, ground.dist(), 0.05f);
		// Looking up finds nothing.
		assertNull(Raycast.cast(w, 0f, 20f, 10f, 0f, 1f, 0f, 100f));
		// Out of reach.
		assertNull(Raycast.cast(w, 0f, 20f, 10f, 0f, -1f, 0f, 5f));

		Brick placed = w.addBrick(new Brick(0, 0f, 2f, 5f, 4f, 4f, 4f, 0, 0xC63C2F, Material.PLASTIC));
		// From above the brick: the brick wins over the ground behind it.
		Raycast.Hit top = Raycast.cast(w, 0.4f, 20f, 5.2f, 0f, -1f, 0f, 100f);
		assertNotNull(top);
		assertTrue(top.isBrick());
		assertEquals(placed.id(), top.brick().id());
		assertEquals(1f, top.ny(), 0.001f);
		assertEquals(4f, top.y(), 0.001f);
		assertEquals(16f, top.dist(), 0.01f);
		// Side hit from +X.
		Raycast.Hit side = Raycast.cast(w, 20f, 2f, 5f, -1f, 0f, 0f, 100f);
		assertNotNull(side);
		assertTrue(side.isBrick());
		assertEquals(1f, side.nx(), 0.001f);
		assertEquals(2f, side.x(), 0.01f);
		assertEquals(18f, side.dist(), 0.01f);
		// A point inside the brick is reported as blocked.
		assertTrue(Raycast.pointBlocked(w, 0f, 2f, 5f));
		assertFalse(Raycast.pointBlocked(w, 10f, 2f, 5f));
	}

	@Test
	void draftPlacementSnapsAndStacksOnSurfaces() {
		WorldData w = new WorldData("Draft", 64);
		BuildTools.Shape cube = BuildTools.SHAPES.get(0);
		Raycast.Hit ground = Raycast.cast(w, 2.4f, 20f, -3.2f, 0f, -1f, 0f, 100f);
		Brick onGround = BuildTools.draft(w, ground, 1f, cube, 0, 0x2F7FD6, Material.PLASTIC);
		assertNotNull(onGround);
		assertEquals(0f, onGround.id());
		assertEquals(2f, onGround.x(), 0.001f);
		assertEquals(-3f, onGround.z(), 0.001f);
		assertEquals(cube.sy() * 0.5f, onGround.y(), 0.001f);
		assertEquals(4f, onGround.sy(), 0.001f);

		Brick base = w.addBrick(onGround);
		Raycast.Hit top = Raycast.cast(w, 2.1f, 30f, -3.1f, 0f, -1f, 0f, 100f);
		assertTrue(top.isBrick());
		Brick stacked = BuildTools.draft(w, top, 1f, BuildTools.SHAPES.get(1), 0, 0xF2A33A, Material.PLASTIC);
		assertNotNull(stacked);
		// brick preset is 4 x 1.25 x 2, sitting on the base brick's top face (y = 4)
		assertEquals(4f + 1.25f * 0.5f, stacked.y(), 0.001f);
		assertEquals(2f, stacked.x(), 0.001f);
		assertEquals(-3f, stacked.z(), 0.001f);

		// Horizontal placement against a side face.
		Raycast.Hit side = Raycast.cast(w, 30f, 2f, -3f, -1f, 0f, 0f, 100f);
		assertNotNull(side);
		assertTrue(side.isBrick());
		Brick beside = BuildTools.draft(w, side, 1f, cube, 0, 0x4FA94C, Material.PLASTIC);
		assertNotNull(beside);
		assertEquals(base.x() + base.extentX() * 0.5f + cube.sx() * 0.5f, beside.x(), 0.001f);
		assertEquals(4f, beside.y(), 0.001f);
		assertEquals(-3f, beside.z(), 0.001f);

		// Rotated draft swaps extents.
		Brick rotated = BuildTools.draft(w, ground, 1f, BuildTools.SHAPES.get(1), 1, 0xF5D547, Material.PLASTIC);
		assertNotNull(rotated);
		assertEquals(1, rotated.rotation());
		assertEquals(2f, rotated.extentX(), 0.001f);
		assertEquals(4f, rotated.extentZ(), 0.001f);

		assertNull(BuildTools.draft(w, null, 1f, cube, 0, 0, Material.PLASTIC));
	}

	@Test
	void resizeKeepsBrickGroundedAndEnforcesLimits() {
		Brick b = new Brick(1, 0f, 2f, 0f, 4f, 4f, 4f, 0, 0xFF0000, Material.PLASTIC);
		Brick bigger = BuildTools.resized(b, 1.25f);
		assertNotNull(bigger);
		assertEquals(5f, bigger.sx(), 0.0001f);
		assertEquals(5f, bigger.sy(), 0.0001f);
		assertEquals(5f, bigger.sz(), 0.0001f);
		// bottom stays at y = 0
		assertEquals(2.5f, bigger.y(), 0.0001f);
		Brick smaller = BuildTools.resized(b, 0.8f);
		assertNotNull(smaller);
		assertEquals(3.2f, smaller.sx(), 0.02f); // rounded to 1/16 stud
		assertEquals(smaller.sy() * 0.5f, smaller.y(), 0.001f);

		Brick tiny = new Brick(1, 0f, 0.5f, 0f, 0.5f, 0.25f, 0.5f, 0, 0xFF0000, Material.PLASTIC);
		assertNull(BuildTools.resized(tiny, 0.8f), "cannot shrink below the minimum brick size");
		assertNull(BuildTools.resized(b, 1000f), "cannot grow beyond the maximum brick size");
		assertNull(BuildTools.resized(b, 0f));
		assertNull(BuildTools.resized(null, 1f));
	}

	@Test
	void localSessionWalksJumpsBuildsAndSaves(@TempDir Path dir) throws Exception {
		EarthflaxPaths paths = EarthflaxPaths.of(dir);
		paths.ensureDirectories();
		PlayerIdentity id = PlayerIdentity.newIdentity("Tester", Instant.now());
		Path saveFile = paths.worldFile("starter-test");
		LocalSession s = LocalSession.open(paths, "starter", id, true, 30f);
		assertNotNull(s.world());
		assertEquals(GameSession.Kind.SINGLEPLAYER, s.kind());
		assertTrue(s.world().brickCount() > 0, "starter template has bricks");
		assertEquals("Tester", s.localUsername());
		// Drain intro events.
		s.drainEvents();

		// Let the player settle on the ground at spawn.
		for (int i = 0; i < 90; i++) {
			s.step(DT, 0f, 0f, false);
		}
		assertTrue(s.body().onGround, "player lands on the ground");
		float startX = s.body().x;
		float startZ = s.body().z;

		float[] mv = PlayerPhysics.movementInput(true, false, false, false, s.body().yaw);
		for (int i = 0; i < 60; i++) {
			s.step(DT, mv[0], mv[1], false);
		}
		float moved = (float) Math.hypot(s.body().x - startX, s.body().z - startZ);
		assertTrue(moved > 5f, "player walks forward, moved " + moved + " studs");

		// Jump (single jump input) and land again.
		s.drainEvents();
		float groundY = s.body().y;
		s.step(DT, 0f, 0f, true);
		assertTrue(s.body().y > groundY || s.body().vy > 0f, "jump leaves the ground");
		for (int i = 0; i < 120; i++) {
			s.step(DT, 0f, 0f, false);
		}
		assertTrue(s.body().onGround, "player lands after jumping");
		List<String> jumpEvents = s.drainEvents();
		assertTrue(jumpEvents.contains("jump"), "jump feedback event: " + jumpEvents);
		assertTrue(jumpEvents.contains("land"), "landing feedback event: " + jumpEvents);

		// Build: place, rotate, delete.
		WorldData w = s.world();
		int before = w.brickCount();
		Raycast.Hit ground = Raycast.cast(w, s.body().x, s.body().y + 30f, s.body().z, 0f, -1f, 0f, 100f);
		assertNotNull(ground);
		Brick draft = BuildTools.draft(w, ground, 1f, BuildTools.SHAPES.get(0), 0, 0x2F7FD6, Material.PLASTIC);
		assertNotNull(draft);
		assertTrue(s.placeBrick(draft));
		assertEquals(before + 1, w.brickCount());
		Brick placed = null;
		for (Brick b : w.bricks()) {
			if (b.color() == 0x2F7FD6 && b.material() == Material.PLASTIC) {
				placed = b;
			}
		}
		assertNotNull(placed, "placed brick exists");
		assertTrue(placed.id() > 0);
		assertTrue(s.updateBrick(placed.withRotation(1)));
		assertEquals(1, w.brick(placed.id()).rotation());
		assertTrue(s.deleteBrick(placed.id()));
		assertEquals(before, w.brickCount());
		assertFalse(s.deleteBrick(placed.id()), "deleting a missing brick reports false");
		List<String> buildEvents = s.drainEvents();
		assertTrue(buildEvents.contains("place"));
		assertTrue(buildEvents.contains("delete"));

		// Commands.
		s.sendChat("/time 6");
		assertEquals(6f, s.worldTime(), 0.001f);
		s.sendChat("hello world");
		GameSession.ChatLine last = s.chat().get(s.chat().size() - 1);
		assertEquals("Tester", last.sender());
		assertEquals("hello world", last.text());
		s.sendChat("/tp 1 50 1");
		assertEquals(1f, s.body().x, 0.05f);
		assertEquals(50f, s.body().y, 0.2f);
		assertEquals(1f, s.body().z, 0.05f);

		// Save explicitly to a file and reload.
		LocalSession savable = LocalSession.open(paths, "starter", id, false, 0f);
		assertNotNull(savable);
		savable.world().name("Starter Test");
		int bricks = savable.world().brickCount();
		savable.saveNow();
		Path saved = paths.worldFile("starter");
		assertTrue(Files.isRegularFile(saved), "single-player template world is saved under worlds/");
		savable.close();
		assertTrue(Files.isRegularFile(saved));
		WorldData reloaded = WorldIO.load(saved);
		assertEquals("Starter Test", reloaded.name());
		assertEquals(bricks, reloaded.brickCount());
	}

	@Test
	void localCheckpointAndVoidRespawn(@TempDir Path dir) throws Exception {
		EarthflaxPaths paths = EarthflaxPaths.of(dir);
		paths.ensureDirectories();
		PlayerIdentity id = PlayerIdentity.newIdentity("Climber", Instant.now());
		WorldData world = WorldTemplates.obby();
		assertFalse(world.checkpoints().isEmpty(), "obby template has checkpoints");
		LocalSession s = LocalSession.of(world, paths.worldFile("obby-test"), id, 0f);
		s.drainEvents();
		Checkpoint cp = world.checkpoints().get(0);
		s.body().teleport(cp.x(), cp.y(), cp.z(), 90f, 0f);
		s.step(DT, 0f, 0f, false);
		assertEquals(cp.name(), s.gameState().checkpoint());
		assertTrue(s.drainEvents().contains("checkpoint"));

		// Drop below the void threshold.
		s.body().teleport(cp.x(), PlayerPhysics.VOID_Y - 5f, cp.z(), 90f, 0f);
		s.step(DT, 0f, 0f, false);
		assertTrue(s.drainEvents().contains("hurt"));
		assertEquals(cp.x(), s.body().x, 0.01f);
		assertEquals(cp.y(), s.body().y, 0.01f);
		assertEquals(cp.z(), s.body().z, 0.01f);
		assertTrue(s.gameState().checkpoint().equals(cp.name()));

		// requestRespawn returns to the checkpoint.
		s.body().teleport(cp.x() + 10f, cp.y(), cp.z(), 0f, 0f);
		s.requestRespawn();
		assertEquals(cp.x(), s.body().x, 0.01f);
		assertEquals(cp.y(), s.body().y, 0.01f);

		// /spawn clears the checkpoint.
		s.sendChat("/spawn");
		assertTrue(s.gameState().checkpoint().isEmpty());
		assertEquals(world.spawn().x(), s.body().x, 0.01f);
		s.close();
	}
}
