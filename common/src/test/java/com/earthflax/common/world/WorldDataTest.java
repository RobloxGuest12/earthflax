package com.earthflax.common.world;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class WorldDataTest {

	@Test
	void bricksGetStableIdsAndCanBeUpdatedAndRemoved() {
		WorldData w = new WorldData("test", 64);
		Brick a = w.addBrick(new Brick(0, 0, 1, 0, 4, 2, 4, 0, 0xFF0000, Material.PLASTIC));
		Brick b = w.addBrick(new Brick(0, 8, 1, 0, 4, 2, 4, 0, 0x00FF00, Material.WOOD));
		assertEquals(1, a.id());
		assertEquals(2, b.id());
		assertEquals(2, w.brickCount());
		assertEquals(a, w.brick(a.id()));

		Brick moved = w.updateBrick(a.withPosition(1, 2, 3).withColor(0x0000FF));
		assertEquals(0x0000FF, w.brick(1).color());
		assertEquals(1f, w.brick(1).x());
		assertEquals(1, moved.id());

		Brick added = w.addBrick(new Brick(0, 4, 1, 4, 2, 2, 2, 0, 0xFFFFFF, Material.METAL));
		assertEquals(3, added.id(), "removed ids are never reused");

		assertNotNull(w.removeBrick(2));
		assertNull(w.brick(2));
		assertNull(w.removeBrick(2));
		assertEquals(2, w.brickCount());
	}

	@Test
	void invalidBricksAreRejected() {
		WorldData w = new WorldData("test", 64);
		assertThrows(IllegalArgumentException.class,
			() -> w.addBrick(new Brick(0, Float.NaN, 0, 0, 1, 1, 1, 0, 0, Material.PLASTIC)));
		assertThrows(IllegalArgumentException.class,
			() -> w.addBrick(new Brick(0, 5000, 0, 0, 1, 1, 1, 0, 0, Material.PLASTIC)));
		assertThrows(IllegalArgumentException.class,
			() -> w.addBrick(new Brick(0, 0, -500, 0, 1, 1, 1, 0, 0, Material.PLASTIC)));
		assertThrows(IllegalArgumentException.class, () -> w.updateBrick(new Brick(99, 0, 0, 0, 1, 1, 1, 0, 0, Material.PLASTIC)));
		assertEquals(0, w.brickCount());
	}

	@Test
	void brickRotationSwapsCollisionFootprint() {
		Brick b = new Brick(1, 0, 0, 0, 6, 1, 2, 1, 0xFFFFFF, Material.PLASTIC);
		assertEquals(2f, b.extentX());
		assertEquals(6f, b.extentZ());
		Brick unrotated = b.withRotation(0);
		assertEquals(6f, unrotated.extentX());
		assertEquals(2f, unrotated.extentZ());
		Brick halfTurn = b.withRotation(2);
		assertEquals(6f, halfTurn.extentX());
		assertEquals(2f, halfTurn.extentZ());
	}

	@Test
	void terrainEditingAndGroundHeight() {
		WorldData w = new WorldData("terrain", 64);
		assertFalse(w.terrainEnabled());
		assertEquals(0f, w.groundHeightAt(0, 0));
		w.editTerrain(0, 0, 3, 2);
		assertTrue(w.terrainEnabled());
		assertEquals(3f, w.groundHeightAt(0, 0));
		assertEquals(0f, w.groundHeightAt(20, 20));
		w.editTerrain(0, 0, -10, 2);
		assertEquals(0f, w.groundHeightAt(0, 0));
		assertTrue(Float.isNaN(w.groundHeightAt(100, 0)), "outside the world has no ground");
	}

	@Test
	void saveLoadRoundTripPreservesEverything(@TempDir Path dir) throws IOException {
		WorldData w = WorldTemplates.obby();
		w.baseplateColor(0x123456);
		w.timeOfDay(21.5f);
		Path file = dir.resolve("obby.efworld");
		WorldIO.save(file, w);

		WorldData loaded = WorldIO.load(file);
		assertEquals(w.name(), loaded.name());
		assertEquals(w.size(), loaded.size());
		assertEquals(w.baseplateColor(), loaded.baseplateColor());
		assertEquals(w.timeOfDay(), loaded.timeOfDay(), 1e-6);
		assertEquals(w.spawn(), loaded.spawn());
		assertEquals(w.brickCount(), loaded.brickCount());
		assertEquals(w.checkpoints(), loaded.checkpoints());
		for (Brick b : w.bricks()) {
			assertEquals(b, loaded.brick(b.id()));
		}
		assertNotNull(loaded.addBrick(new Brick(0, 1, 1, 1, 1, 1, 1, 0, 0xFFFFFF, Material.PLASTIC)));
	}

	@Test
	void loadRejectsForeignFilesAndSanitizesBadData(@TempDir Path dir) throws IOException {
		Path bogus = dir.resolve("bogus.efworld");
		Files.writeString(bogus, "{\"format\":\"something-else\"}");
		assertThrows(IOException.class, () -> WorldIO.load(bogus));
		Files.writeString(bogus, "not json at all");
		assertThrows(IOException.class, () -> WorldIO.load(bogus));

		WorldData w = WorldIO.fromJson("{\"format\":\"efworld\",\"name\":\"x\",\"size\":999999,"
			+ "\"bricks\":[{\"id\":-4,\"x\":1,\"y\":1,\"z\":1,\"sx\":99999,\"sy\":0,\"sz\":1},"
			+ "{\"id\":-4,\"x\":4,\"y\":1,\"z\":4,\"sx\":1,\"sy\":1,\"sz\":1}, null,"
			+ "{\"id\":50,\"x\":999999,\"y\":1,\"z\":1,\"sx\":1,\"sy\":1,\"sz\":1}],"
			+ "\"spawn\":{\"x\":0,\"y\":0,\"z\":0,\"yaw\":720}}");
		assertEquals(WorldData.MAX_SIZE, w.size());
		assertEquals(2, w.brickCount(), "out-of-bounds bricks are dropped, duplicates kept with fresh ids");
		Brick b = w.brick(1);
		assertNotNull(b);
		assertEquals(Brick.MAX_SIZE, b.sx());
		assertEquals(Brick.MIN_SIZE, b.sy());
		Brick second = w.bricks().iterator().next().id() == 1 ? w.bricks().stream().skip(1).findFirst().orElseThrow() : w.bricks().iterator().next();
		assertEquals(2, second.id(), "duplicate id gets the next free id");
		assertEquals(0, w.spawn().yaw());

		// A field with the wrong JSON type makes the document invalid rather than guessing.
		assertThrows(IOException.class, () -> WorldIO.fromJson("{\"format\":\"efworld\",\"bricks\":[{\"x\":\"bad\"}]}"));
	}

	@Test
	void templatesAreValid() {
		for (String id : WorldTemplates.ALL) {
			WorldData w = WorldTemplates.create(id);
			assertTrue(w.brickCount() > 0 || WorldTemplates.BASEPLATE.equals(id));
			assertTrue(w.size() >= WorldData.MIN_SIZE && w.size() <= WorldData.MAX_SIZE);
			assertFalse(PlayerPhysicsProbe.insideSolid(w, w.spawn()), "spawn must not be inside a solid: " + id);
		}
	}

	@Test
	void copyIsIndependent() {
		WorldData w = WorldTemplates.starter();
		WorldData c = w.copy();
		c.addBrick(new Brick(0, 0, 3, 0, 1, 1, 1, 0, 0xFFFFFF, Material.PLASTIC));
		assertNotEquals(w.brickCount(), c.brickCount());
		int rev = w.revision();
		w.touch();
		assertEquals(rev + 1, w.revision());
	}

	/** Small helper so this test does not depend on the physics package's public API details. */
	static final class PlayerPhysicsProbe {
		static boolean insideSolid(WorldData w, SpawnPoint s) {
			return com.earthflax.common.physics.PlayerPhysics.collides(w, s.x(), s.y() + 0.01f, s.z());
		}
	}
}
