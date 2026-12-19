package com.earthflax.common.physics;

import com.earthflax.common.world.Brick;
import com.earthflax.common.world.SpawnPoint;
import com.earthflax.common.world.WorldData;

/**
 * Deterministic character physics shared by the client (prediction) and the
 * authoritative server. Pure Java, fixed-step friendly, no rendering deps.
 *
 * <p>Classic feel: fast run speed, strong gravity and a snappy jump.
 */
public final class PlayerPhysics {

	public static final float HALF_WIDTH = 1.0f;
	public static final float HEIGHT = 5.0f;
	public static final float EYE_HEIGHT = 4.5f;
	public static final float WALK_SPEED = 16.0f;
	public static final float JUMP_SPEED = 42.0f;
	public static final float GRAVITY = 180.0f;
	public static final float MAX_FALL_SPEED = 220.0f;
	public static final float GROUND_ACCEL = 110f;
	public static final float AIR_ACCEL = 36f;
	public static final float FIXED_DT = 1f / 60f;
	/** Falling below this height counts as falling out of the world. */
	public static final float VOID_Y = -48f;
	private static final float EPS = 1e-4f;

	private PlayerPhysics() {
	}

	/**
	 * Converts key input into a world-space movement direction. The result has
	 * a length of at most 1.
	 *
	 * @param yawDegrees the camera yaw (0 looks toward -Z, 90 toward +X)
	 * @return {moveX, moveZ}
	 */
	public static float[] movementInput(boolean forward, boolean back, boolean left, boolean right, float yawDegrees) {
		float fwd = (forward ? 1f : 0f) - (back ? 1f : 0f);
		float strafe = (right ? 1f : 0f) - (left ? 1f : 0f);
		if (fwd == 0f && strafe == 0f) {
			return new float[] {0f, 0f};
		}
		double yaw = Math.toRadians(yawDegrees);
		float fx = (float) Math.sin(yaw);
		float fz = (float) -Math.cos(yaw);
		float rx = (float) Math.cos(yaw);
		float rz = (float) Math.sin(yaw);
		float mx = fx * fwd + rx * strafe;
		float mz = fz * fwd + rz * strafe;
		float len = (float) Math.sqrt(mx * mx + mz * mz);
		if (len > 1f) {
			mx /= len;
			mz /= len;
		}
		return new float[] {mx, mz};
	}

	/** Advances the body by one fixed physics step. */
	public static void step(WorldData world, PlayerBody body, float inputX, float inputZ, boolean jump, float dt) {
		// Sanitize input: the server must never trust client values.
		float mx = Float.isFinite(inputX) ? inputX : 0f;
		float mz = Float.isFinite(inputZ) ? inputZ : 0f;
		float len = (float) Math.sqrt(mx * mx + mz * mz);
		if (len > 1f) {
			mx /= len;
			mz /= len;
		}
		if (!Float.isFinite(body.vx) || !Float.isFinite(body.vy) || !Float.isFinite(body.vz)) {
			body.vx = 0f;
			body.vy = 0f;
			body.vz = 0f;
		}

		float targetVx = mx * WALK_SPEED;
		float targetVz = mz * WALK_SPEED;
		float accel = body.onGround ? GROUND_ACCEL : AIR_ACCEL;
		body.vx = approach(body.vx, targetVx, accel * dt);
		body.vz = approach(body.vz, targetVz, accel * dt);

		if (jump && body.onGround) {
			body.vy = JUMP_SPEED;
			body.onGround = false;
		}
		body.vy = Math.max(-MAX_FALL_SPEED, body.vy - GRAVITY * dt);

		float maxSpeed = Math.max(Math.abs(body.vx), Math.max(Math.abs(body.vy), Math.abs(body.vz)));
		int substeps = (int) Math.ceil((maxSpeed * dt) / 0.4f);
		substeps = Math.max(1, Math.min(12, substeps));
		float sdt = dt / substeps;

		boolean landed = false;
		for (int i = 0; i < substeps; i++) {
			// X axis
			if (body.vx != 0f) {
				float nx = body.x + body.vx * sdt;
				if (collides(world, nx, body.y, body.z)) {
					body.x = contactX(world, body.x, body.y, body.z, nx);
					body.vx = 0f;
				} else {
					body.x = nx;
				}
			}
			// Z axis
			if (body.vz != 0f) {
				float nz = body.z + body.vz * sdt;
				if (collides(world, body.x, body.y, nz)) {
					body.z = contactZ(world, body.x, body.y, body.z, nz);
					body.vz = 0f;
				} else {
					body.z = nz;
				}
			}
			// Y axis
			if (body.vy != 0f) {
				float ny = body.y + body.vy * sdt;
				if (collides(world, body.x, ny, body.z)) {
					body.y = contactY(world, body.x, body.y, body.z, ny);
					if (body.vy < 0f) {
						landed = true;
					}
					body.vy = 0f;
				} else {
					body.y = ny;
				}
			}
		}
		body.onGround = landed;
	}

	// Binary search for the free position closest to a blocked target so the
	// character rests exactly on surfaces instead of hovering a fraction above.

	private static float contactX(WorldData world, float from, float y, float z, float blocked) {
		float lo = from;
		float hi = blocked;
		for (int i = 0; i < 10; i++) {
			float mid = (lo + hi) * 0.5f;
			if (collides(world, mid, y, z)) {
				hi = mid;
			} else {
				lo = mid;
			}
		}
		return lo;
	}

	private static float contactZ(WorldData world, float x, float y, float from, float blocked) {
		float lo = from;
		float hi = blocked;
		for (int i = 0; i < 10; i++) {
			float mid = (lo + hi) * 0.5f;
			if (collides(world, x, y, mid)) {
				hi = mid;
			} else {
				lo = mid;
			}
		}
		return lo;
	}

	private static float contactY(WorldData world, float x, float from, float z, float blocked) {
		float lo = from;
		float hi = blocked;
		for (int i = 0; i < 10; i++) {
			float mid = (lo + hi) * 0.5f;
			if (collides(world, x, mid, z)) {
				hi = mid;
			} else {
				lo = mid;
			}
		}
		return lo;
	}

	/**
	 * True when a player box centred at feet position (x, y, z) intersects the
	 * baseplate, a terrain column or a solid brick.
	 */
	public static boolean collides(WorldData world, float x, float y, float z) {
		if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) {
			return true;
		}
		float minX = x - HALF_WIDTH;
		float maxX = x + HALF_WIDTH;
		float minY = y;
		float maxY = y + HEIGHT;
		float minZ = z - HALF_WIDTH;
		float maxZ = z + HALF_WIDTH;

		// Baseplate: top at y = 0, thickness 4 studs.
		float half = world.size() * 0.5f;
		if (minX < half && maxX > -half && minZ < half && maxZ > -half
			&& minY < 0f && maxY > -WorldData.BASEPLATE_THICKNESS) {
			return true;
		}

		// Terrain columns overlapping the footprint.
		if (world.terrainEnabled()) {
			float cell = WorldData.terrainCell();
			int cx0 = world.columnOf(minX + EPS);
			int cx1 = world.columnOf(maxX - EPS);
			int cz0 = world.columnOf(minZ + EPS);
			int cz1 = world.columnOf(maxZ - EPS);
			int cols = world.terrainColumns();
			for (int cz = Math.max(0, cz0); cz <= Math.min(cols - 1, cz1); cz++) {
				for (int cx = Math.max(0, cx0); cx <= Math.min(cols - 1, cx1); cx++) {
					int h = world.terrainHeight(cx, cz);
					if (h <= 0f) {
						continue;
					}
					float x0 = -half + cx * cell;
					float x1 = x0 + cell;
					float z0 = -half + cz * cell;
					float z1 = z0 + cell;
					if (minX < x1 && maxX > x0 && minZ < z1 && maxZ > z0 && minY < h && maxY > 0f) {
						return true;
					}
				}
			}
		}

		// Solid bricks.
		for (Brick brick : world.bricks()) {
			if (!brick.material().solid()) {
				continue;
			}
			float bx = brick.extentX() * 0.5f;
			float by = brick.sy() * 0.5f;
			float bz = brick.extentZ() * 0.5f;
			if (minX < brick.x() + bx && maxX > brick.x() - bx
				&& minY < brick.y() + by && maxY > brick.y() - by
				&& minZ < brick.z() + bz && maxZ > brick.z() - bz) {
				return true;
			}
		}
		return false;
	}

	/** Highest standable surface directly below the feet at x/z, or NaN when outside the world. */
	public static float groundHeight(WorldData world, float x, float z) {
		float half = world.size() * 0.5f;
		if (x < -half || x > half || z < -half || z > half) {
			// Bricks outside the baseplate may still be stood on.
			float best = Float.NaN;
			for (Brick b : world.bricks()) {
				if (!b.material().solid()) {
					continue;
				}
				if (Math.abs(x - b.x()) <= b.extentX() * 0.5f && Math.abs(z - b.z()) <= b.extentZ() * 0.5f) {
					float top = b.y() + b.sy() * 0.5f;
					if (Float.isNaN(best) || top > best) {
						best = top;
					}
				}
			}
			return best;
		}
		float g = world.groundHeightAt(x, z);
		for (Brick b : world.bricks()) {
			if (!b.material().solid()) {
				continue;
			}
			if (Math.abs(x - b.x()) <= b.extentX() * 0.5f && Math.abs(z - b.z()) <= b.extentZ() * 0.5f) {
				float top = b.y() + b.sy() * 0.5f;
				if (Float.isNaN(g) || top > g) {
					g = top;
				}
			}
		}
		return g;
	}

	/** Resets a body to a spawn point. */
	public static void respawn(PlayerBody body, SpawnPoint spawn) {
		body.teleport(spawn.x(), spawn.y(), spawn.z(), spawn.yaw(), 0f);
	}

	private static float approach(float current, float target, float maxDelta) {
		float diff = target - current;
		if (diff > maxDelta) {
			return current + maxDelta;
		}
		if (diff < -maxDelta) {
			return current - maxDelta;
		}
		return target;
	}
}
