package com.earthflax.common.world;

import com.earthflax.common.identity.AvatarConfig;
import com.earthflax.common.physics.Aabb;

import java.util.Objects;

/**
 * A single classic brick: a box with a position (center), size, quarter-turn
 * rotation around the Y axis, color and material. Bricks are immutable; edits
 * produce new instances, which keeps snapshots and server state consistent.
 */
public final class Brick {

	public static final float MIN_SIZE = 0.25f;
	public static final float MAX_SIZE = 512f;
	public static final int DEFAULT_COLOR = 0xC63C2F;

	private int id;
	private float x;
	private float y;
	private float z;
	private float sx;
	private float sy;
	private float sz;
	private int rotation;
	private int color;
	private Material material;

	private Brick() {
		// for Gson
	}

	public Brick(int id, float x, float y, float z, float sx, float sy, float sz, int rotation, int color,
		Material material) {
		this.id = id;
		this.x = x;
		this.y = y;
		this.z = z;
		this.sx = clampSize(sx);
		this.sy = clampSize(sy);
		this.sz = clampSize(sz);
		this.rotation = Math.floorMod(rotation, 4);
		this.color = color & 0xFFFFFF;
		this.material = material == null ? Material.PLASTIC : material;
	}

	public static Brick cube(int id, float cx, float cy, float cz, float size, int color, Material material) {
		return new Brick(id, cx, cy, cz, size, size, size, 0, color, material);
	}

	public int id() {
		return id;
	}

	public float x() {
		return x;
	}

	public float y() {
		return y;
	}

	public float z() {
		return z;
	}

	public float sx() {
		return sx;
	}

	public float sy() {
		return sy;
	}

	public float sz() {
		return sz;
	}

	/** Quarter turns around Y, 0..3. */
	public int rotation() {
		return rotation;
	}

	public int color() {
		return color & 0xFFFFFF;
	}

	public Material material() {
		return material == null ? Material.PLASTIC : material;
	}

	/** True when the footprint is swapped because of a 90/270 degree rotation. */
	public boolean rotatedQuarter() {
		return (rotation & 1) == 1;
	}

	/** Extent along world X after rotation. */
	public float extentX() {
		return rotatedQuarter() ? sz : sx;
	}

	/** Extent along world Z after rotation. */
	public float extentZ() {
		return rotatedQuarter() ? sx : sz;
	}

	public Aabb bounds() {
		return Aabb.ofCenter(x, y, z, extentX(), sy, extentZ());
	}

	/** A copy with a new id. */
	public Brick withId(int newId) {
		return new Brick(newId, x, y, z, sx, sy, sz, rotation, color, material);
	}

	public Brick withPosition(float nx, float ny, float nz) {
		return new Brick(id, nx, ny, nz, sx, sy, sz, rotation, color, material);
	}

	public Brick withSize(float nsx, float nsy, float nsz) {
		return new Brick(id, x, y, z, nsx, nsy, nsz, rotation, color, material);
	}

	public Brick withRotation(int nrotation) {
		return new Brick(id, x, y, z, sx, sy, sz, nrotation, color, material);
	}

	public Brick withColor(int ncolor) {
		return new Brick(id, x, y, z, sx, sy, sz, rotation, ncolor, material);
	}

	public Brick withMaterial(Material nmaterial) {
		return new Brick(id, x, y, z, sx, sy, sz, rotation, color, nmaterial);
	}

	/** Replaces every field except the id (used by building tools). */
	public Brick withShape(float nx, float ny, float nz, float nsx, float nsy, float nsz, int nrotation,
		int ncolor, Material nmaterial) {
		return new Brick(id, nx, ny, nz, nsx, nsy, nsz, nrotation, ncolor, nmaterial);
	}

	/** Returns a validated copy, repairing anything that arrived malformed. */
	public Brick sanitized() {
		return new Brick(id, x, y, z, sx, sy, sz, rotation, color, material);
	}

	private static float clampSize(float v) {
		if (Float.isNaN(v)) {
			return 1f;
		}
		return Math.max(MIN_SIZE, Math.min(MAX_SIZE, v));
	}

	@Override
	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (!(o instanceof Brick b)) {
			return false;
		}
		return id == b.id && Float.compare(x, b.x) == 0 && Float.compare(y, b.y) == 0 && Float.compare(z, b.z) == 0
			&& Float.compare(sx, b.sx) == 0 && Float.compare(sy, b.sy) == 0 && Float.compare(sz, b.sz) == 0
			&& rotation == b.rotation && color() == b.color() && material() == b.material();
	}

	@Override
	public int hashCode() {
		return Objects.hash(id, x, y, z, sx, sy, sz, rotation, color(), material());
	}

	@Override
	public String toString() {
		return "Brick#" + id + "[" + x + "," + y + "," + z + " size " + sx + "x" + sy + "x" + sz + " rot "
			+ rotation + " #" + AvatarConfig.rgbToHex(color) + " " + material().key() + "]";
	}
}
