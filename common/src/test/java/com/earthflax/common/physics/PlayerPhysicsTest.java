package com.earthflax.common.physics;

import com.earthflax.common.world.Brick;
import com.earthflax.common.world.Material;
import com.earthflax.common.world.SpawnPoint;
import com.earthflax.common.world.WorldData;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PlayerPhysicsTest {

	private static void simulate(WorldData w, PlayerBody b, float mx, float mz, boolean jump, int steps) {
		for (int i = 0; i < steps; i++) {
			PlayerPhysics.step(w, b, mx, mz, jump, PlayerPhysics.FIXED_DT);
		}
	}

	@Test
	void fallsAndLandsOnBaseplate() {
		WorldData w = new WorldData("flat", 64);
		PlayerBody b = new PlayerBody();
		b.y = 20f;
		assertFalse(b.onGround);
		simulate(w, b, 0, 0, false, 240);
		assertTrue(b.onGround);
		assertEquals(0f, b.y, 1e-3);
		assertEquals(0f, b.vy, 1e-4);
	}

	@Test
	void jumpLeavesGroundAndLandsAgain() {
		WorldData w = new WorldData("flat", 64);
		PlayerBody b = new PlayerBody();
		simulate(w, b, 0, 0, false, 5);
		assertTrue(b.onGround);
		PlayerPhysics.step(w, b, 0, 0, true, PlayerPhysics.FIXED_DT);
		assertFalse(b.onGround);
		assertTrue(b.vy > 0f);
		float peak = 0f;
		for (int i = 0; i < 120; i++) {
			PlayerPhysics.step(w, b, 0, 0, false, PlayerPhysics.FIXED_DT);
			peak = Math.max(peak, b.y);
		}
		assertTrue(peak > 3f && peak < 7f, "classic jump height around 5 studs, was " + peak);
		assertTrue(b.onGround);
		assertEquals(0f, b.y, 1e-3);
	}

	@Test
	void walksAtWalkSpeedInFacingDirection() {
		WorldData w = new WorldData("flat", 128);
		PlayerBody b = new PlayerBody();
		simulate(w, b, 0, 0, false, 5);
		float[] input = PlayerPhysics.movementInput(true, false, false, false, 0f);
		simulate(w, b, input[0], input[1], false, 120);
		assertEquals(0f, b.x, 1e-3);
		assertTrue(b.z < -29f && b.z > -33f, "two seconds walking toward -Z, z=" + b.z);
		assertEquals(-PlayerPhysics.WALK_SPEED, b.vz, 0.01f);
		assertTrue(b.onGround);

		float[] right = PlayerPhysics.movementInput(false, false, false, true, 0f);
		assertEquals(1f, right[0], 1e-5);
		assertEquals(0f, right[1], 1e-5);
		float[] diag = PlayerPhysics.movementInput(true, false, false, true, 0f);
		assertEquals(1f, Math.sqrt(diag[0] * diag[0] + diag[1] * diag[1]), 1e-5, "diagonal input is normalized");
	}

	@Test
	void solidBricksBlockAndSupportThePlayerButWaterDoesNot() {
		WorldData w = new WorldData("flat", 64);
		w.addBrick(new Brick(0, 0, 2, -8, 8, 4, 4, 0, 0xFFFFFF, Material.PLASTIC)); // top at y=4
		PlayerBody b = new PlayerBody();
		b.z = -3f;
		b.y = 0f;
		simulate(w, b, 0, 0, false, 5);
		// Walking into the brick wall must stop at z = -5 (brick front face at z=-6, player half width 1)
		simulate(w, b, 0, -1, false, 120);
		assertTrue(b.z >= -5.05f, "blocked by the wall, z=" + b.z);
		assertEquals(0f, b.y, 1e-3, "did not climb the wall");

		// Drop onto the brick
		PlayerBody d = new PlayerBody();
		d.x = 0f;
		d.z = -8f;
		d.y = 12f;
		simulate(w, d, 0, 0, false, 180);
		assertTrue(d.onGround);
		assertEquals(4f, d.y, 1e-3);

		// Water is passable and not solid
		WorldData ww = new WorldData("water", 64);
		ww.addBrick(new Brick(0, 0, 2, -8, 8, 4, 4, 0, 0x2E86D1, Material.WATER));
		PlayerBody s = new PlayerBody();
		s.z = -3f;
		s.onGround = true;
		simulate(ww, s, 0, -1, false, 60);
		assertTrue(s.z < -6f, "wandered into the water volume, z=" + s.z);
	}

	@Test
	void rotatedBrickUsesRotatedFootprint() {
		WorldData w = new WorldData("flat", 64);
		// 8 wide on X, 2 deep on Z, rotated 90 degrees -> 2 wide on X, 8 deep on Z
		w.addBrick(new Brick(0, 0, 1f, -8, 8, 2, 2, 1, 0xFFFFFF, Material.PLASTIC));
		assertTrue(PlayerPhysics.collides(w, 0f, 1.5f, -8f), "inside the rotated footprint");
		assertFalse(PlayerPhysics.collides(w, 3f, 1.5f, -8f), "outside the rotated footprint");
	}

	@Test
	void terrainSupportsAndBlocks() {
		WorldData w = new WorldData("hills", 64);
		for (int cx = 0; cx < w.terrainColumns(); cx++) {
			for (int cz = 0; cz < w.terrainColumns(); cz++) {
				w.setTerrainHeight(cx, cz, 3);
			}
		}
		PlayerBody b = new PlayerBody();
		b.y = 8f;
		simulate(w, b, 0, 0, false, 120);
		assertTrue(b.onGround);
		assertEquals(3f, b.y, 1e-3);

		// A 10-stud pillar next to flat ground blocks horizontal movement.
		WorldData w2 = new WorldData("pillar", 64);
		w2.editTerrain(10f, 0f, 10, 1);
		assertTrue(w2.terrainHeight(w2.columnOf(10f), w2.columnOf(0f)) > 3);
		PlayerBody c = new PlayerBody();
		c.z = 0f;
		simulate(w2, c, 0, 0, false, 5);
		float[] right = PlayerPhysics.movementInput(false, false, false, true, 0f);
		simulate(w2, c, right[0], right[1], false, 180);
		// The 3-wide pillar spans x = 8..12; the player must stop with its centre at x <= 7.
		assertTrue(c.x <= 7.05f, "should be stopped by the pillar's left face, x=" + c.x);
		assertEquals(0f, c.y, 1e-3);
	}

	@Test
	void canWalkOffBaseplateEdge() {
		WorldData w = new WorldData("small", 16);
		PlayerBody b = new PlayerBody();
		b.x = 7f;
		simulate(w, b, 0, 0, false, 5);
		assertTrue(b.onGround);
		simulate(w, b, 1, 0, false, 90);
		assertTrue(b.x > 8f, "walked past the edge");
		assertTrue(b.y < 0f, "falling off the edge, y=" + b.y);
	}

	@Test
	void spawnPointRespawn() {
		PlayerBody b = new PlayerBody();
		PlayerPhysics.respawn(b, new SpawnPoint(3, 4, 5, 90));
		assertEquals(3f, b.x);
		assertEquals(4f, b.y);
		assertEquals(5f, b.z);
		assertEquals(90f, b.yaw);
	}
}
