package com.earthflax.engine;

import com.earthflax.common.world.Material;

/**
 * Deterministically generated, tileable grayscale textures. They are white-ish
 * (values near 1.0) so the vertex colour of each brick or terrain quad tints
 * them, and they never depend on external image files (safe asset loading).
 */
public final class ProceduralTextures {

	public static final int SIZE = 64;

	private ProceduralTextures() {
	}

	/** 2x2 stud pattern per tile with a raised lit top and a dark rim. */
	public static int[] studs(int size) {
		int[] px = new int[size * size];
		int cell = Math.max(4, size / 2);
		float inner = cell * 0.29f;
		float outer = cell * 0.37f;
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				float fx = (x % cell) - cell * 0.5f + 0.5f;
				float fy = (y % cell) - cell * 0.5f + 0.5f;
				float d = (float) Math.sqrt(fx * fx + fy * fy);
				float v;
				if (d <= inner) {
					// Stud top: bright with a soft directional highlight from the top-left.
					v = 1.0f + 0.05f * (-(fx + fy) / cell);
				} else if (d <= outer) {
					// Rim: dark on the lower-right, lighter on the upper-left.
					v = 0.80f - 0.14f * ((fx + fy) / (outer * 1.4f));
				} else {
					v = 0.86f + 0.04f * (hash(x, y, 3) - 0.5f);
				}
				px[y * size + x] = gray(v);
			}
		}
		return px;
	}

	public static int[] plastic(int size) {
		int[] px = new int[size * size];
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				float v = 0.95f + 0.035f * (hash(x / 2, y / 2, 7) - 0.5f)
					+ 0.02f * (float) Math.sin((x + y) * 2.0 * Math.PI * 2 / size);
				px[y * size + x] = gray(v);
			}
		}
		return px;
	}

	public static int[] grass(int size) {
		int[] px = new int[size * size];
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				float n = hash(x, y, 11);
				float low = (float) Math.sin(x * 2.0 * Math.PI * 3 / size) * (float) Math.sin(y * 2.0 * Math.PI * 5 / size);
				float v = 0.80f + 0.08f * low + 0.14f * (n - 0.5f);
				if (n > 0.88f) {
					v -= 0.12f;
				} else if (n < 0.10f) {
					v += 0.08f;
				}
				px[y * size + x] = gray(v);
			}
		}
		return px;
	}

	public static int[] wood(int size) {
		int[] px = new int[size * size];
		int plank = Math.max(4, size / 4);
		for (int y = 0; y < size; y++) {
			int row = y / plank;
			int localY = y % plank;
			for (int x = 0; x < size; x++) {
				float grain = (float) Math.sin((x + row * 13) * 2.0 * Math.PI * 2 / size
					+ 1.8f * (float) Math.sin(y * 2.0 * Math.PI * 2 / size + row));
				float v = 0.84f + 0.08f * grain + 0.07f * (hash(x / 2, y, 21 + row) - 0.5f);
				if (localY == 0) {
					v = 0.55f; // gap between planks
				} else if (localY == 1) {
					v += 0.08f;
				}
				int seam = (row % 2 == 0 ? 0 : size / 2);
				if (Math.floorMod(x - seam, size) == 0) {
					v *= 0.62f;
				}
				px[y * size + x] = gray(v);
			}
		}
		return px;
	}

	public static int[] metal(int size) {
		int[] px = new int[size * size];
		int plate = Math.max(8, size / 2);
		for (int y = 0; y < size; y++) {
			float rowTone = 0.86f + 0.08f * (hash(0, y, 31) - 0.5f);
			for (int x = 0; x < size; x++) {
				float v = rowTone + 0.07f * (hash(x / 4, y, 33) - 0.5f) + 0.04f * (hash(x, y, 35) - 0.5f);
				int lx = x % plate;
				int ly = y % plate;
				if (lx == 0 || ly == 0) {
					v = 0.66f;
				} else if (lx == 1 || ly == 1) {
					v += 0.06f;
				}
				// Rivets near plate corners.
				int rx = Math.min(lx, plate - lx);
				int ry = Math.min(ly, plate - ly);
				if (rx >= 2 && rx <= 5 && ry >= 2 && ry <= 5) {
					v = 1.0f;
				}
				px[y * size + x] = gray(v);
			}
		}
		return px;
	}

	public static int[] sand(int size) {
		int[] px = new int[size * size];
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				float n = hash(x, y, 41);
				float ripple = (float) Math.sin((x + 2 * y) * 2.0 * Math.PI * 3 / size);
				float v = 0.92f + 0.05f * ripple + 0.10f * (n - 0.5f);
				if (n > 0.94f) {
					v -= 0.16f;
				}
				px[y * size + x] = gray(v);
			}
		}
		return px;
	}

	public static int[] water(int size) {
		int[] px = new int[size * size];
		for (int y = 0; y < size; y++) {
			for (int x = 0; x < size; x++) {
				float wave = (float) Math.sin(x * 2.0 * Math.PI * 2 / size + 2.2f * (float) Math.sin(y * 2.0 * Math.PI * 2 / size));
				float wave2 = (float) Math.sin((x - y) * 2.0 * Math.PI * 3 / size);
				float v = 0.86f + 0.11f * wave + 0.06f * wave2;
				px[y * size + x] = gray(v);
			}
		}
		return px;
	}

	/** Side texture for a material (water included). */
	public static int[] forMaterial(Material material, int size) {
		return switch (material) {
			case GRASS -> grass(size);
			case WOOD -> wood(size);
			case METAL -> metal(size);
			case WATER -> water(size);
			case SAND -> sand(size);
			case PLASTIC -> plastic(size);
		};
	}

	static float hash(int x, int y, int seed) {
		int h = x * 374761393 + y * 668265263 + seed * 1274126177;
		h = (h ^ (h >>> 13)) * 1274126177;
		h ^= (h >>> 16);
		return (h & 0xFFFFFF) / (float) 0xFFFFFF;
	}

	static int gray(float value) {
		int c = Math.max(0, Math.min(255, (int) (value * 255f + 0.5f)));
		return 0xFF000000 | (c << 16) | (c << 8) | c;
	}
}
