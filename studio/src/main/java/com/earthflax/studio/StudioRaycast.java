package com.earthflax.studio;

import com.earthflax.common.physics.Aabb;
import com.earthflax.common.world.Brick;
import com.earthflax.common.world.Checkpoint;
import com.earthflax.common.world.SpawnPoint;
import com.earthflax.common.world.WorldData;
import com.earthflax.engine.Camera;
import org.joml.Vector3f;

import java.util.List;

/**
 * Ray casting for the Studio viewport: bricks, the spawn marker, checkpoint
 * markers and the terrain/baseplate surface. Pure geometry, shared with tests.
 */
public final class StudioRaycast {

	public static final float MARKER_HALF = 1.1f;
	public static final float MARKER_HEIGHT = 3f;

	/** What a ray hit belongs to. */
	public enum Kind {
		BRICK, GROUND, SPAWN, CHECKPOINT
	}

	/**
	 * A ray hit.
	 *
	 * @param kind            what was hit
	 * @param brick           the brick for {@link Kind#BRICK}, else null
	 * @param checkpointIndex index for {@link Kind#CHECKPOINT}, else -1
	 * @param x,y,z           hit point
	 * @param nx,ny,nz        outward normal
	 * @param dist            distance from the ray origin
	 */
	public record Hit(Kind kind, Brick brick, int checkpointIndex, float x, float y, float z,
		float nx, float ny, float nz, float dist) {

		public boolean isBrick() {
			return kind == Kind.BRICK;
		}

		public boolean isGround() {
			return kind == Kind.GROUND;
		}
	}

	private StudioRaycast() {
	}

	/** Casts a ray (direction normalized) and returns the nearest hit within maxDist, or null. */
	public static Hit cast(WorldData world, float ox, float oy, float oz, float dx, float dy, float dz, float maxDist) {
		if (world == null || maxDist <= 0f) {
			return null;
		}
		Hit best = null;
		double bestT = maxDist;

		for (Brick b : world.bricks()) {
			Aabb box = b.bounds();
			double[] t = intersectAabb(ox, oy, oz, dx, dy, dz, box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
			if (t != null && t[0] >= 0 && t[0] < bestT) {
				bestT = t[0];
				best = new Hit(Kind.BRICK, b, -1, (float) (ox + dx * t[0]), (float) (oy + dy * t[0]),
					(float) (oz + dz * t[0]), (float) t[1], (float) t[2], (float) t[3], (float) t[0]);
			}
		}

		SpawnPoint spawn = world.spawn();
		double[] ts = intersectAabb(ox, oy, oz, dx, dy, dz, spawn.x() - MARKER_HALF, spawn.y(), spawn.z() - MARKER_HALF,
			spawn.x() + MARKER_HALF, spawn.y() + MARKER_HEIGHT, spawn.z() + MARKER_HALF);
		if (ts != null && ts[0] >= 0 && ts[0] < bestT) {
			bestT = ts[0];
			best = new Hit(Kind.SPAWN, null, -1, (float) (ox + dx * ts[0]), (float) (oy + dy * ts[0]),
				(float) (oz + dz * ts[0]), (float) ts[1], (float) ts[2], (float) ts[3], (float) ts[0]);
		}

		List<Checkpoint> checkpoints = world.checkpoints();
		for (int i = 0; i < checkpoints.size(); i++) {
			Checkpoint cp = checkpoints.get(i);
			double[] tc = intersectAabb(ox, oy, oz, dx, dy, dz, cp.x() - MARKER_HALF, cp.y(), cp.z() - MARKER_HALF,
				cp.x() + MARKER_HALF, cp.y() + MARKER_HEIGHT, cp.z() + MARKER_HALF);
			if (tc != null && tc[0] >= 0 && tc[0] < bestT) {
				bestT = tc[0];
				best = new Hit(Kind.CHECKPOINT, null, i, (float) (ox + dx * tc[0]), (float) (oy + dy * tc[0]),
					(float) (oz + dz * tc[0]), (float) tc[1], (float) tc[2], (float) tc[3], (float) tc[0]);
			}
		}

		float limit = (float) Math.min(bestT, maxDist);
		if (Math.abs(dy) > 1e-5f) {
			float stepSize = 0.25f;
			float prevT = 0f;
			float prevDiff = surfaceDiff(world, ox, oy, oz, dx, dy, dz, 0f);
			if (prevDiff > 0f) {
				for (float t = stepSize; t <= limit + stepSize; t += stepSize) {
					float tc = Math.min(t, limit);
					float diff = surfaceDiff(world, ox, oy, oz, dx, dy, dz, tc);
					if (diff <= 0f) {
						float lo = prevT;
						float hi = tc;
						for (int i = 0; i < 12; i++) {
							float mid = (lo + hi) * 0.5f;
							if (surfaceDiff(world, ox, oy, oz, dx, dy, dz, mid) > 0f) {
								lo = mid;
							} else {
								hi = mid;
							}
						}
						float tHit = (lo + hi) * 0.5f;
						if (tHit < bestT) {
							float hx = ox + dx * tHit;
							float hz = oz + dz * tHit;
							best = new Hit(Kind.GROUND, null, -1, hx, surfaceHeight(world, hx, hz), hz, 0f, 1f, 0f, tHit);
							bestT = tHit;
						}
						break;
					}
					prevT = tc;
					prevDiff = diff;
					if (tc >= limit) {
						break;
					}
				}
			}
		}
		return best;
	}

	/** Height of the walkable ground at (x, z), or NaN outside the baseplate. */
	public static float surfaceHeight(WorldData world, float x, float z) {
		float g = world.groundHeightAt(x, z);
		return Float.isNaN(g) ? Float.NaN : Math.max(0f, g);
	}

	private static float surfaceDiff(WorldData world, float ox, float oy, float oz, float dx, float dy, float dz, float t) {
		float x = ox + dx * t;
		float z = oz + dz * t;
		float surface = surfaceHeight(world, x, z);
		if (Float.isNaN(surface)) {
			return 1f; // outside the baseplate: nothing to hit
		}
		return (oy + dy * t) - surface;
	}

	/**
	 * Slab test. Returns {t, nx, ny, nz} for the nearest forward hit, or null.
	 */
	public static double[] intersectAabb(double ox, double oy, double oz, double dx, double dy, double dz,
		double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
		double tmin = -Double.MAX_VALUE;
		double tmax = Double.MAX_VALUE;
		int axis = -1;
		double sign = 1;
		double[] o = {ox, oy, oz};
		double[] d = {dx, dy, dz};
		double[] lo = {minX, minY, minZ};
		double[] hi = {maxX, maxY, maxZ};
		for (int i = 0; i < 3; i++) {
			if (Math.abs(d[i]) < 1e-9) {
				if (o[i] < lo[i] || o[i] > hi[i]) {
					return null;
				}
				continue;
			}
			double t1 = (lo[i] - o[i]) / d[i];
			double t2 = (hi[i] - o[i]) / d[i];
			double s = -1;
			if (t1 > t2) {
				double tmp = t1;
				t1 = t2;
				t2 = tmp;
				s = 1;
			}
			if (t1 > tmin) {
				tmin = t1;
				axis = i;
				sign = s;
			}
			if (t2 < tmax) {
				tmax = t2;
			}
			if (tmin > tmax) {
				return null;
			}
		}
		if (tmax < 0 || tmin < 0 || axis < 0) {
			return null;
		}
		return new double[] {tmin, axis == 0 ? sign : 0, axis == 1 ? sign : 0, axis == 2 ? sign : 0};
	}

	/**
	 * Computes a normalized world-space ray through a pixel inside the
	 * viewport rectangle (pixel coordinates relative to the viewport's
	 * top-left corner).
	 */
	public static Vector3f rayDirection(Camera cam, float relX, float relY, float viewW, float viewH) {
		float safeW = Math.max(1f, viewW);
		float safeH = Math.max(1f, viewH);
		float ndcX = (relX / safeW) * 2f - 1f;
		float ndcY = 1f - (relY / safeH) * 2f;
		float tan = (float) Math.tan(Math.toRadians(Math.max(10f, Math.min(140f, cam.fov))) * 0.5f);
		Vector3f f = cam.forward();
		Vector3f r = cam.right();
		Vector3f u = new Vector3f(r).cross(f).normalize();
		Vector3f dir = new Vector3f(f)
			.fma(ndcX * tan * Math.max(0.05f, cam.aspect), r)
			.fma(ndcY * tan, u);
		return dir.normalize();
	}
}
