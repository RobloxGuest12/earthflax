package com.earthflax.engine;

import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * A crisp, non-antialiased ASCII bitmap font atlas generated at runtime from
 * an installed monospaced system font (Consolas, Courier New or the Java
 * logical monospaced font). No font files ship with the game, which keeps
 * asset loading free of external binaries.
 */
public final class BitmapFont implements AutoCloseable {

	public static final int FIRST_CHAR = 32;
	public static final int LAST_CHAR = 126;
	private static final int COLS = 16;
	private static final int ROWS = 6;

	private final Texture atlas;
	private final int cellW;
	private final int cellH;
	private final int advance;
	private final int lineHeightPx;
	private final float[] u0 = new float[LAST_CHAR - FIRST_CHAR + 1];
	private final float[] v0 = new float[LAST_CHAR - FIRST_CHAR + 1];
	private final float[] u1 = new float[LAST_CHAR - FIRST_CHAR + 1];
	private final float[] v1 = new float[LAST_CHAR - FIRST_CHAR + 1];
	private final float[] glyphWidth = new float[LAST_CHAR - FIRST_CHAR + 1];

	public BitmapFont() {
		this(22);
	}

	public BitmapFont(int fontSize) {
		Font font = pickFont(fontSize);
		BufferedImage probe = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
		int ascent;
		int descent;
		int glyphAdvance;
		BufferedImage atlasImage;
		Graphics2D pg = probe.createGraphics();
		try {
			FontMetrics fm = pg.getFontMetrics(font);
			ascent = fm.getAscent();
			descent = fm.getDescent();
			glyphAdvance = Math.max(1, fm.charWidth('M'));
			cellW = glyphAdvance + 2;
			cellH = ascent + descent + 3;
			lineHeightPx = cellH;
			atlasImage = new BufferedImage(COLS * cellW, ROWS * cellH, BufferedImage.TYPE_INT_ARGB);
		} finally {
			pg.dispose();
		}
		Graphics2D g = atlasImage.createGraphics();
		try {
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
			g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_OFF);
			g.setFont(font);
			g.setColor(java.awt.Color.WHITE);
			for (int c = FIRST_CHAR; c <= LAST_CHAR; c++) {
				int idx = c - FIRST_CHAR;
				int col = idx % COLS;
				int row = idx / COLS;
				int gx = col * cellW + 1;
				int gy = row * cellH + ascent + 1;
				g.drawString(String.valueOf((char) c), gx, gy);
				u0[idx] = (float) (col * cellW) / atlasImage.getWidth();
				u1[idx] = (float) ((col + 1) * cellW) / atlasImage.getWidth();
				v0[idx] = (float) (row * cellH) / atlasImage.getHeight();
				v1[idx] = (float) ((row + 1) * cellH) / atlasImage.getHeight();
				glyphWidth[idx] = glyphAdvance;
			}
		} finally {
			g.dispose();
		}
		advance = glyphAdvance + 2;
		int[] pixels = atlasImage.getRGB(0, 0, atlasImage.getWidth(), atlasImage.getHeight(), null, 0, atlasImage.getWidth());
		// Normalize RGB to opaque white so tinting only scales alpha coverage.
		for (int i = 0; i < pixels.length; i++) {
			int alpha = (pixels[i] >>> 24) & 0xFF;
			pixels[i] = (alpha << 24) | 0x00FFFFFF;
		}
		atlas = Texture.createPixelated(atlasImage.getWidth(), atlasImage.getHeight(), pixels, false);
	}

	private static Font pickFont(int size) {
		Set<String> families = new HashSet<>();
		try {
			families.addAll(Arrays.asList(GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()));
		} catch (Throwable ignored) {
			// Headless or restricted environment: fall back to the logical font.
		}
		for (String candidate : new String[] {"Consolas", "Courier New", "DejaVu Sans Mono", "Liberation Mono"}) {
			if (families.contains(candidate)) {
				return new Font(candidate, Font.BOLD, size);
			}
		}
		return new Font(Font.MONOSPACED, Font.BOLD, size);
	}

	public Texture atlas() {
		return atlas;
	}

	public float lineHeight(float scale) {
		return lineHeightPx * scale;
	}

	public float textWidth(CharSequence text, float scale) {
		if (text == null) {
			return 0f;
		}
		int longest = 0;
		int current = 0;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '\n') {
				longest = Math.max(longest, current);
				current = 0;
			} else if (c != '\r') {
				current += advance;
			}
		}
		return Math.max(longest, current) * scale - 2f * scale;
	}

	/** Number of lines in a (possibly multi-line) string. */
	public int lineCount(CharSequence text) {
		if (text == null || text.length() == 0) {
			return 1;
		}
		int lines = 1;
		for (int i = 0; i < text.length(); i++) {
			if (text.charAt(i) == '\n') {
				lines++;
			}
		}
		return lines;
	}

	int advance() {
		return advance;
	}

	int cellW() {
		return cellW;
	}

	int cellH() {
		return cellH;
	}

	int index(char c) {
		if (c < FIRST_CHAR || c > LAST_CHAR) {
			return '?' - FIRST_CHAR;
		}
		return c - FIRST_CHAR;
	}

	float u0(char c) {
		return u0[index(c)];
	}

	float v0(char c) {
		return v0[index(c)];
	}

	float u1(char c) {
		return u1[index(c)];
	}

	float v1(char c) {
		return v1[index(c)];
	}

	@Override
	public void close() {
		atlas.close();
	}
}
