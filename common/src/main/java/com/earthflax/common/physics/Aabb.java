package com.earthflax.common.physics;

/** Axis-aligned bounding box in world studs. */
public record Aabb(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {

	public static Aabb ofCenter(float cx, float cy, float cz, float sx, float sy, float sz) {
		float hx = sx * 0.5f;
		float hy = sy * 0.5f;
		float hz = sz * 0.5f;
		return new Aabb(cx - hx, cy - hy, cz - hz, cx + hx, cy + hy, cz + hz);
	}

	public boolean intersects(Aabb o) {
		return minX < o.maxX && maxX > o.minX
			&& minY < o.maxY && maxY > o.minY
			&& minZ < o.maxZ && maxZ > o.minZ;
	}

	public boolean contains(float x, float y, float z) {
		return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
	}

	public Aabb expand(float dx, float dy, float dz) {
		return new Aabb(minX - dx, minY - dy, minZ - dz, maxX + dx, maxY + dy, maxZ + dz);
	}

	public float centerX() {
		return (minX + maxX) * 0.5f;
	}

	public float centerY() {
		return (minY + maxY) * 0.5f;
	}

	public float centerZ() {
		return (minZ + maxZ) * 0.5f;
	}

	public float sizeX() {
		return maxX - minX;
	}

	public float sizeY() {
		return maxY - minY;
	}

	public float sizeZ() {
		return maxZ - minZ;
	}
}
