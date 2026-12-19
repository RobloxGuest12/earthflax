package com.earthflax.studio;

import com.earthflax.common.world.Brick;
import com.earthflax.common.world.Material;
import com.earthflax.common.world.WorldData;

import java.util.List;

/**
 * Palette, shape presets and brick-shaping math used by Studio's asset
 * browser, placement tool and properties panel. Everything here is pure and
 * shared with the unit tests.
 */
public final class StudioAssets {

	/** Preset block sizes available in the shape browser. */
	public record Shape(String name, float sx, float sy, float sz) {
	}

	public static final List<Shape> SHAPES = List.of(
		new Shape("Cube", 4f, 4f, 4f),
		new Shape("Brick", 4f, 1.25f, 2f),
		new Shape("Slab", 6f, 0.5f, 6f),
		new Shape("Block", 2f, 2f, 2f),
		new Shape("Pillar", 1.25f, 6f, 1.25f),
		new Shape("Plate", 8f, 0.5f, 8f),
		new Shape("Wall", 8f, 6f, 1f),
		new Shape("Rod", 0.5f, 4f, 0.5f)
	);

	/** Classic 12-colour builder palette. */
	public static final int[] PALETTE = {
		0xC63C2F, 0x2F7FD6, 0x4FA94C, 0xF2A33A, 0xF5D547, 0x8E5BD9,
		0xE86FA8, 0xF2F2F2, 0x3A3F4A, 0x8C5A32, 0x4FD6C8, 0x1B1F27
	};

	public static final String[] PALETTE_NAMES = {
		"Brick Red", "Azure Blue", "Leaf Green", "Tangerine", "Sun Yellow", "Royal Purple",
		"Bubblegum", "White", "Charcoal", "Chocolate", "Teal", "Midnight"
	};

	public static final int[] RAINBOW_BASES = {
		0x2F7FD6, 0x4FA94C, 0xF2A33A, 0xF5D547, 0x8E5BD9, 0xE86FA8, 0x4FD6C8, 0xF2F2F2
	};

	public static final float MIN_DIM = Brick.MIN_SIZE;
	public static final float MAX_DIM = 64f;

	private StudioAssets() {
	}

	public static int paletteColor(int index) {
		return PALETTE[Math.floorMod(index, PALETTE.length)];
	}

	public static String paletteName(int index) {
		return PALETTE_NAMES[Math.floorMod(index, PALETTE_NAMES.length)];
	}

	public static int nearestPaletteIndex(int rgb) {
		int best = 0;
		double bestDist = Double.MAX_VALUE;
		for (int i = 0; i < PALETTE.length; i++) {
			int c = PALETTE[i];
			int dr = ((c >> 16) & 0xFF) - ((rgb >> 16) & 0xFF);
			int dg = ((c >> 8) & 0xFF) - ((rgb >> 8) & 0xFF);
			int db = (c & 0xFF) - (rgb & 0xFF);
			double d = dr * dr + dg * dg + db * db;
			if (d < bestDist) {
				bestDist = d;
				best = i;
			}
		}
		return best;
	}

	public static String hex(int rgb) {
		return String.format("#%06X", rgb & 0xFFFFFF);
	}

	/** Snaps a coordinate to the nearest multiple of step (minimum 0.25). */
	public static float snap(float value, float step) {
		float s = Math.max(0.25f, step);
		return Math.round(value / s) * s;
	}

	private static float round16(float value) {
		return Math.round(value * 16f) / 16f;
	}

	/** World-space X extent of a brick with the given raw X/Z size and rotation. */
	public static float extentX(float sx, float sz, int rotation) {
		return (rotation & 1) == 1 ? sz : sx;
	}

	/** World-space Z extent of a brick with the given raw X/Z size and rotation. */
	public static float extentZ(float sx, float sz, int rotation) {
		return (rotation & 1) == 1 ? sx : sz;
	}

	/**
	 * Builds the draft brick that the Placing tool would add for a ray hit.
	 * Mirrors the in-game placement rules: snap to the grid, rest on the ground,
	 * stack on top faces and butt against side faces.
	 */
	public static Brick draft(WorldData world, StudioRaycast.Hit hit, float gridSnap, Shape shape, int rotation,
		int color, Material material) {
		if (world == null || hit == null || shape == null) {
			return null;
		}
		if (hit.kind() != StudioRaycast.Kind.GROUND && hit.kind() != StudioRaycast.Kind.BRICK) {
			return null;
		}
		float step = Math.max(0.5f, gridSnap);
		float sx = shape.sx();
		float sy = shape.sy();
		float sz = shape.sz();
		int rot = Math.floorMod(rotation, 4);
		float ex = extentX(sx, sz, rot);
		float ez = extentZ(sx, sz, rot);
		float x;
		float y;
		float z;
		Brick b = hit.brick();
		if (b == null) {
			x = snap(hit.x(), step);
			z = snap(hit.z(), step);
			y = snap(hit.y(), 0.25f) + sy * 0.5f;
		} else if (Math.abs(hit.ny()) > 0.5f) {
			x = snap(hit.x(), step);
			z = snap(hit.z(), step);
			float face = hit.ny() > 0 ? b.y() + b.sy() * 0.5f : b.y() - b.sy() * 0.5f;
			y = face + (hit.ny() > 0 ? sy * 0.5f : -sy * 0.5f);
		} else if (Math.abs(hit.nx()) > 0.5f) {
			float half = b.extentX() * 0.5f;
			x = hit.nx() > 0 ? b.x() + half + ex * 0.5f : b.x() - half - ex * 0.5f;
			z = snap(hit.z(), step);
			y = snap(hit.y(), 0.5f) + sy * 0.5f;
		} else {
			float half = b.extentZ() * 0.5f;
			z = hit.nz() > 0 ? b.z() + half + ez * 0.5f : b.z() - half - ez * 0.5f;
			x = snap(hit.x(), step);
			y = snap(hit.y(), 0.5f) + sy * 0.5f;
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

	/** True when the brick is within world bounds and size limits. */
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
		}
		return true;
	}

	/**
	 * Scales one axis (0 = X, 1 = Y, 2 = Z) of a brick by {@code factor},
	 * rounded to 1/16 stud. Vertical scaling keeps the brick resting on its
	 * bottom face. Returns null when the size would leave the allowed range.
	 */
	public static Brick resized(Brick brick, int axis, float factor) {
		if (brick == null || !Float.isFinite(factor) || factor <= 0f) {
			return null;
		}
		if (axis < 0 || axis > 2) {
			return null;
		}
		float sx = brick.sx();
		float sy = brick.sy();
		float sz = brick.sz();
		float nsx = sx;
		float nsy = sy;
		float nsz = sz;
		if (axis == 0) {
			nsx = round16(sx * factor);
		} else if (axis == 1) {
			nsy = round16(sy * factor);
		} else {
			nsz = round16(sz * factor);
		}
		if (nsx < MIN_DIM || nsy < MIN_DIM || nsz < MIN_DIM || nsx > MAX_DIM || nsy > MAX_DIM || nsz > MAX_DIM) {
			return null;
		}
		if (nsx == sx && nsy == sy && nsz == sz) {
			return null;
		}
		float bottom = brick.y() - brick.sy() * 0.5f;
		float ny = bottom + nsy * 0.5f;
		return brick.withSize(nsx, nsy, nsz).withPosition(brick.x(), ny, brick.z());
	}

	/** Short human description of a brick for panels and toasts. */
	public static String describe(Brick b) {
		if (b == null) {
			return "nothing";
		}
		return "#" + b.id() + " " + b.material().displayName() + " " + fmt(b.sx()) + "x" + fmt(b.sy()) + "x" + fmt(b.sz())
			+ " " + hex(b.color());
	}

	public static String fmt(float v) {
		if (Math.abs(v - Math.round(v)) < 0.001f) {
			return Integer.toString(Math.round(v));
		}
		String s = String.format(java.util.Locale.ROOT, "%.2f", v);
		while (s.contains(".") && (s.endsWith("0") || s.endsWith("."))) {
			s = s.substring(0, s.length() - 1);
		}
		return s;
	}
}
