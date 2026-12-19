package com.earthflax.game;

import com.earthflax.common.physics.Aabb;
import com.earthflax.common.world.Brick;
import com.earthflax.common.world.WorldData;

/**
 * Ray casting used for build targeting in the game client and Studio.
 * Bricks are tested as axis-aligned boxes (their rotated extents), and the
 * baseplate/terrain is intersected by marching the ray and bisecting the hit.
 */
public final class Raycast {

	private Raycast() {
	}

	/**
	 * A ray hit against a brick or the ground.
	 *
	 * @param brick  the hit brick, or null for terrain/baseplate
	 * @param x,y,z  hit point
	 * @param nx,ny,nz outward surface normal
	 * @param dist   distance from the ray origin
	 */
	public record Hit(Brick brick, float x, float y, float z, float nx, float ny, float nz, float dist) {
		public boolean isBrick() {
			return brick != null;
		}
	}

	/** Casts a ray (direction must be normalized) and returns the nearest hit within maxDist, or null. */
	public static Hit cast(WorldData world, float ox, float oy, float oz, float dx, float dy, float dz, float maxDist) {
		if (world == null || maxDist <= 0f) {
			return null;
		}
		Hit best = null;
		double bestT = maxDist;
		for (Brick b : world.bricks()) {
			Aabb box = b.bounds();
			double[] t = intersectAabb(ox, oy, oz, dx, dy, dz, box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
			if (t == null) {
				continue;
			}
			if (t[0] >= 0 && t[0] < bestT) {
				bestT = t[0];
				best = new Hit(b, (float) (ox + dx * t[0]), (float) (oy + dy * t[0]), (float) (oz + dz * t[0]),
					(float) t[1], (float) t[2], (float) t[3], (float) t[0]);
			}
		}
		// Ground (baseplate top + terrain) by ray marching, only refining when it can beat the best brick hit.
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
							float hy = oy + dy * tHit;
							float hz = oz + dz * tHit;
							best = new Hit(null, hx, surfaceHeight(world, hx, hz), hz, 0f, 1f, 0f, tHit);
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
		if (Float.isNaN(g)) {
			return Float.NaN;
		}
		return Math.max(0f, g);
	}

	/** Positive while the ray point is above the walkable surface. */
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
		double nx = axis == 0 ? sign : 0;
		double ny = axis == 1 ? sign : 0;
		double nz = axis == 2 ? sign : 0;
		return new double[] {tmin, nx, ny, nz};
	}

	/** True when a point lies inside a brick (used for camera collision). */
	public static boolean pointBlocked(WorldData world, float x, float y, float z) {
		if (world == null) {
			return false;
		}
		for (Brick b : world.bricks()) {
			if (b.bounds().contains(x, y, z)) {
				return true;
			}
		}
		return false;
	}
}
