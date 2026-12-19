package com.earthflax.engine;

import com.earthflax.common.identity.AvatarConfig;

/** Generates the 16x16 classic face textures (opaque, skin-coloured background). */
final class FaceTextures {

	static final int SIZE = 16;
	private static final int INK = 0xFF1D1A19;
	private static final int WHITE = 0xFFF4F4F4;
	private static final int MOUTH_RED = 0xFF8E2F2F;

	private FaceTextures() {
	}

	static int[] create(String face, String headHex) {
		int skin = 0xFF000000 | AvatarConfig.hexToRgb(headHex);
		int[] px = new int[SIZE * SIZE];
		java.util.Arrays.fill(px, skin);
		String f = face == null ? "smile" : face;
		switch (f) {
			case "classic" -> {
				eyes(px);
				hline(px, 5, 10, 11, INK);
				hline(px, 5, 11, 11, INK);
			}
			case "cool" -> {
				eyes(px);
				// smirk: straight mouth with the right corner raised
				hline(px, 5, 11, 9, INK);
				hline(px, 5, 12, 9, INK);
				px[10 * SIZE + 10] = INK;
				px[10 * SIZE + 11] = INK;
				px[9 * SIZE + 11] = INK;
				px[9 * SIZE + 12] = INK;
			}
			case "wink" -> {
				// left eye open, right eye closed in a horizontal line
				rect(px, 3, 5, 4, 6, INK);
				hline(px, 11, 6, 13, INK);
				smile(px);
			}
			case "worried" -> {
				// slanted eyebrows, open mouth
				px[3 * SIZE + 3] = INK;
				px[4 * SIZE + 4] = INK;
				px[3 * SIZE + 12] = INK;
				px[4 * SIZE + 11] = INK;
				eyes(px);
				rect(px, 7, 11, 8, 12, MOUTH_RED);
				px[11 * SIZE + 7] = INK;
				px[11 * SIZE + 8] = INK;
			}
			case "shades" -> {
				rect(px, 2, 5, 6, 7, INK);
				rect(px, 9, 5, 13, 7, INK);
				rect(px, 7, 5, 8, 6, INK);
				rect(px, 0, 5, 1, 5, INK);
				rect(px, 14, 5, 15, 5, INK);
				px[5 * SIZE + 3] = WHITE;
				px[5 * SIZE + 10] = WHITE;
				smile(px);
			}
			case "smile" -> {
				eyes(px);
				smile(px);
			}
			default -> {
				// Unknown face names are sanitized by AvatarConfig; fall back to a plain smile.
				eyes(px);
				smile(px);
			}
		}
		return px;
	}

	private static void eyes(int[] px) {
		rect(px, 3, 5, 4, 6, INK);
		rect(px, 11, 5, 12, 6, INK);
	}

	private static void smile(int[] px) {
		px[10 * SIZE + 4] = INK;
		px[10 * SIZE + 12] = INK;
		px[11 * SIZE + 5] = INK;
		px[11 * SIZE + 11] = INK;
		px[12 * SIZE + 6] = INK;
		px[12 * SIZE + 7] = INK;
		px[12 * SIZE + 8] = INK;
		px[12 * SIZE + 9] = INK;
		px[12 * SIZE + 10] = INK;
		px[11 * SIZE + 6] = INK;
		px[11 * SIZE + 7] = INK;
		px[11 * SIZE + 8] = INK;
		px[11 * SIZE + 9] = INK;
		px[11 * SIZE + 10] = INK;
	}

	private static void rect(int[] px, int x0, int y0, int x1, int y1, int color) {
		for (int y = y0; y <= y1; y++) {
			for (int x = x0; x <= x1; x++) {
				px[y * SIZE + x] = color;
			}
		}
	}

	private static void hline(int[] px, int x0, int y, int x1, int color) {
		rect(px, x0, y, x1, y, color);
	}
}
