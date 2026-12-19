package com.earthflax.game;

import com.earthflax.common.world.Brick;
import com.earthflax.common.world.Material;
import com.earthflax.common.world.WorldData;

import java.util.List;
import java.util.Locale;

/**
 * Brick placement presets and palette shared by the game build mode and the
 * Studio toolbar. Pure math so it can be unit tested without OpenGL.
 */
public final class BuildTools {

	private BuildTools() {
	}

	public record Shape(String name, float sx, float sy, float sz) {
	}

	public static final List<Shape> SHAPES = List.of(
		new Shape("Cube", 4f, 4f, 4f),
		new Shape("Brick", 4f, 1.25f, 2f),
		new Shape("Slab", 6f, 0.5f, 6f),
		new Shape("Wall", 8f, 6f, 1f),
		new Shape("Pillar", 2f, 8f, 2f),
		new Shape("Tile", 2f, 0.4f, 2f));

	/** Classic sandbox palette: index 0 is the default red brick colour. */
	public static final int[] PALETTE = {
		0xC63C2F, 0xF2A33A, 0xF5D547, 0x4FA94C, 0x2F7FD6, 0x7B4FC9,
		0xEDEDED, 0x3A3F47, 0x8B5A2B, 0xE86AA6, 0x35C4C0, 0xF2E6C9
	};

	public static final String[] PALETTE_NAMES = {
		"Brick Red", "Orange", "Gold", "Leaf Green", "Bright Blue", "Purple",
		"White", "Charcoal", "Brown", "Pink", "Teal", "Sand"
	};

	public static String paletteName(int index) {
		return PALETTE_NAMES[Math.floorMod(index, PALETTE_NAMES.length)];
	}

	public static int paletteColor(int index) {
		return PALETTE[Math.floorMod(index, PALETTE.length)];
	}

	public static Material[] materials() {
		return Material.values();
	}

	public static float snap(float value, float step) {
		float s = Math.max(0.25f, step);
		return Math.round(value / s) * s;
	}

	/**
	 * Computes where a new brick of the given shape would go when placed at a
	 * ray hit. Returns null when there is no hit or the result is out of bounds.
	 *
	 * @param rotation quarter turns (0..3); rotated bricks swap their X/Z extents for snapping
	 */
	public static Brick draft(WorldData world, Raycast.Hit hit, float gridSnap, Shape shape, int rotation, int color, Material material) {
		if (hit == null || shape == null) {
			return null;
		}
		float step = Math.max(0.5f, gridSnap);
		float sx = shape.sx();
		float sy = shape.sy();
		float sz = shape.sz();
		int rot = Math.floorMod(rotation, 4);
		float ex = (rot & 1) == 1 ? sz : sx;
		float ez = (rot & 1) == 1 ? sx : sz;
		float x;
		float y;
		float z;
		if (hit.brick() == null) {
			x = snap(hit.x(), step);
			z = snap(hit.z(), step);
			y = snap(hit.y(), 0.25f) + sy * 0.5f;
		} else {
			Brick b = hit.brick();
			if (Math.abs(hit.ny()) > 0.5f) {
				x = snap(hit.x(), step);
				z = snap(hit.z(), step);
				float face = hit.ny() > 0 ? b.y() + b.sy() * 0.5f : b.y() - b.sy() * 0.5f;
				y = face + (hit.ny() > 0 ? sy * 0.5f : -sy * 0.5f);
			} else if (Math.abs(hit.nx()) > 0.5f) {
				float half = b.rotatedQuarter() ? b.sz() * 0.5f : b.sx() * 0.5f;
				x = hit.nx() > 0 ? b.x() + half + ex * 0.5f : b.x() - half - ex * 0.5f;
				z = snap(hit.z(), step);
				y = snap(hit.y(), 0.5f) + sy * 0.5f;
			} else {
				float half = b.rotatedQuarter() ? b.sx() * 0.5f : b.sz() * 0.5f;
				z = hit.nz() > 0 ? b.z() + half + ez * 0.5f : b.z() - half - ez * 0.5f;
				x = snap(hit.x(), step);
				y = snap(hit.y(), 0.5f) + sy * 0.5f;
			}
		}
		if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) {
			return null;
		}
		Brick draft = new Brick(0, x, y, z, sx, sy, sz, rot, color, material == null ? Material.PLASTIC : material).sanitized();
		if (!valid(world, draft)) {
			return null;
		}
		return draft;
	}

	/**
	 * Validates a draft against world bounds (size + margin enforced by WorldData.validateBrick).
	 * A null world accepts any finite brick within the global limits.
	 */
	public static boolean valid(WorldData world, Brick brick) {
		if (brick == null) {
			return false;
		}
		if (brick.sx() < Brick.MIN_SIZE || brick.sy() < Brick.MIN_SIZE || brick.sz() < Brick.MIN_SIZE
			|| brick.sx() > Brick.MAX_SIZE || brick.sy() > Brick.MAX_SIZE || brick.sz() > Brick.MAX_SIZE) {
			return false;
		}
		if (world != null) {
			try {
				world.validateBrick(brick);
			} catch (IllegalArgumentException e) {
				return false;
			}
		} else {
			float lateral = WorldData.DEFAULT_SIZE + 256f;
			if (Math.abs(brick.x()) > lateral || Math.abs(brick.z()) > lateral || brick.y() < -64f || brick.y() > 1024f) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Resizes a brick by a multiplicative factor while keeping its bottom face in place,
	 * so resized pillars stay standing on the ground.
	 *
	 * @return the resized brick, or null when the factor would exceed brick limits
	 */
	public static Brick resized(Brick brick, float factor) {
		if (brick == null || factor <= 0f) {
			return null;
		}
		float nsx = brick.sx() * factor;
		float nsy = brick.sy() * factor;
		float nsz = brick.sz() * factor;
		if (nsx < Brick.MIN_SIZE || nsy < Brick.MIN_SIZE || nsz < Brick.MIN_SIZE
			|| nsx > Brick.MAX_SIZE || nsy > Brick.MAX_SIZE || nsz > Brick.MAX_SIZE) {
			return null;
		}
		float bottom = brick.y() - brick.sy() * 0.5f;
		// Round to 1/16 stud so repeated resizes do not accumulate float noise.
		nsx = Math.round(nsx * 16f) / 16f;
		nsy = Math.round(nsy * 16f) / 16f;
		nsz = Math.round(nsz * 16f) / 16f;
		float ny = bottom + nsy * 0.5f;
		return brick.withSize(nsx, nsy, nsz).withPosition(brick.x(), ny, brick.z());
	}

	public static String describe(Brick brick) {
		if (brick == null) {
			return "";
		}
		return String.format(Locale.ROOT, "%s %sx%sx%s rot %d", brick.material().displayName(),
			trim(brick.sx()), trim(brick.sy()), trim(brick.sz()), brick.rotation());
	}

	private static String trim(float v) {
		if (Math.abs(v - Math.round(v)) < 0.001f) {
			return Integer.toString(Math.round(v));
		}
		return String.format(Locale.ROOT, "%.2f", v);
	}
}
