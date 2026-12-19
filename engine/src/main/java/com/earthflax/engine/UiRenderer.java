package com.earthflax.engine;

import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * Immediate-mode 2D renderer for HUDs, menus and Studio panels. Coordinates
 * are in framebuffer pixels with the origin at the top-left. Draw calls keep
 * their submission order; consecutive quads that use the same texture are
 * batched into a single draw.
 */
public final class UiRenderer implements AutoCloseable {

	private static final int FLOATS_PER_VERTEX = 8; // x, y, u, v, r, g, b, a

	/** One dynamic vertex buffer bound to a texture. */
	private static final class Batch {
		final int vao;
		final int vbo;
		float[] data = new float[FLOATS_PER_VERTEX * 6 * 64];
		int floats;
		FloatBuffer direct = MemoryUtil.memAllocFloat(1024);

		Batch() {
			vao = GL30.glGenVertexArrays();
			vbo = GL15.glGenBuffers();
			GL30.glBindVertexArray(vao);
			GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
			int stride = FLOATS_PER_VERTEX * Float.BYTES;
			GL20.glEnableVertexAttribArray(0);
			GL20.glVertexAttribPointer(0, 2, GL11.GL_FLOAT, false, stride, 0L);
			GL20.glEnableVertexAttribArray(1);
			GL20.glVertexAttribPointer(1, 2, GL11.GL_FLOAT, false, stride, 8L);
			GL20.glEnableVertexAttribArray(2);
			GL20.glVertexAttribPointer(2, 4, GL11.GL_FLOAT, false, stride, 16L);
			GL30.glBindVertexArray(0);
		}

		void ensure(int extraFloats) {
			if (floats + extraFloats > data.length) {
				int newSize = data.length * 2;
				while (newSize < floats + extraFloats) {
					newSize *= 2;
				}
				data = java.util.Arrays.copyOf(data, newSize);
			}
		}

		void vert(float x, float y, float u, float v, float r, float g, float b, float a) {
			int o = floats;
			data[o] = x;
			data[o + 1] = y;
			data[o + 2] = u;
			data[o + 3] = v;
			data[o + 4] = r;
			data[o + 5] = g;
			data[o + 6] = b;
			data[o + 7] = a;
			floats = o + FLOATS_PER_VERTEX;
		}

		void flush() {
			if (floats == 0) {
				return;
			}
			if (direct.capacity() < floats) {
				MemoryUtil.memFree(direct);
				direct = MemoryUtil.memAllocFloat(floats * 2);
			}
			direct.clear();
			direct.put(data, 0, floats);
			direct.flip();
			GL30.glBindVertexArray(vao);
			GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
			GL15.glBufferData(GL15.GL_ARRAY_BUFFER, direct, GL15.GL_DYNAMIC_DRAW);
			GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, floats / FLOATS_PER_VERTEX);
			GL30.glBindVertexArray(0);
			direct.clear();
			floats = 0;
		}

		void dispose() {
			MemoryUtil.memFree(direct);
			direct = null;
			GL15.glDeleteBuffers(vbo);
			GL30.glDeleteVertexArrays(vao);
		}
	}

	private final ShaderProgram shader;
	private final BitmapFont font;
	private final Texture white;
	private final Matrix4f projection = new Matrix4f();
	private final Map<Texture, Batch> batches = new HashMap<>();
	private Batch current;
	private Texture currentTexture;
	private int width = 1;
	private int height = 1;
	private boolean drawing;
	private boolean closed;

	public UiRenderer() {
		this(new BitmapFont());
	}

	public UiRenderer(BitmapFont font) {
		this.font = font;
		this.shader = ShaderProgram.fromResource("ui");
		this.white = Texture.white();
	}

	public BitmapFont font() {
		return font;
	}

	public int width() {
		return width;
	}

	public int height() {
		return height;
	}

	/** Starts a UI frame for a framebuffer of the given pixel size. */
	public void begin(int framebufferWidth, int framebufferHeight) {
		width = Math.max(1, framebufferWidth);
		height = Math.max(1, framebufferHeight);
		projection.identity().setOrtho(0f, width, height, 0f, -1f, 1f);
		GL11.glDisable(GL11.GL_DEPTH_TEST);
		GL11.glDisable(GL11.GL_CULL_FACE);
		GL11.glEnable(GL11.GL_BLEND);
		GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
		shader.use();
		shader.set("uProjection", projection);
		shader.set("uTexture", 0);
		current = null;
		currentTexture = null;
		drawing = true;
	}

	/** Flushes pending geometry and restores GL state for 3D rendering. */
	public void end() {
		if (!drawing) {
			return;
		}
		if (current != null) {
			current.flush();
		}
		current = null;
		currentTexture = null;
		drawing = false;
		GL20.glUseProgram(0);
		GL11.glDisable(GL11.GL_BLEND);
		GL11.glEnable(GL11.GL_DEPTH_TEST);
	}

	public boolean isDrawing() {
		return drawing;
	}

	private Batch batch(Texture texture) {
		if (!drawing) {
			throw new IllegalStateException("UiRenderer.begin() must be called first");
		}
		if (currentTexture == texture) {
			return current;
		}
		if (current != null) {
			current.flush();
		}
		Batch b = batches.get(texture);
		if (b == null) {
			b = new Batch();
			batches.put(texture, b);
		}
		texture.bind(0);
		current = b;
		currentTexture = texture;
		return b;
	}

	private static float[] rgba(int argb) {
		return new float[] {
			((argb >> 16) & 0xFF) / 255f,
			((argb >> 8) & 0xFF) / 255f,
			(argb & 0xFF) / 255f,
			((argb >>> 24) & 0xFF) / 255f
		};
	}

	private static float alphaOf(int argb) {
		return ((argb >>> 24) & 0xFF) / 255f;
	}

	private static int withAlpha(int argb, float alpha) {
		int a = Math.max(0, Math.min(255, Math.round(alpha * 255f * alphaOf(argb))));
		return (a << 24) | (argb & 0xFFFFFF);
	}

	// ------------------------------------------------------------------
	// Primitives
	// ------------------------------------------------------------------

	public void rect(float x, float y, float w, float h, int argb) {
		float a = alphaOf(argb);
		if (a <= 0f) {
			return;
		}
		float[] c = rgba(argb);
		Batch b = batch(white);
		b.ensure(FLOATS_PER_VERTEX * 6);
		b.vert(x, y, 0f, 0f, c[0], c[1], c[2], c[3]);
		b.vert(x + w, y, 1f, 0f, c[0], c[1], c[2], c[3]);
		b.vert(x + w, y + h, 1f, 1f, c[0], c[1], c[2], c[3]);
		b.vert(x, y, 0f, 0f, c[0], c[1], c[2], c[3]);
		b.vert(x + w, y + h, 1f, 1f, c[0], c[1], c[2], c[3]);
		b.vert(x, y + h, 0f, 1f, c[0], c[1], c[2], c[3]);
	}

	/** Vertical gradient rectangle (top colour to bottom colour). */
	public void rectVertical(float x, float y, float w, float h, int topArgb, int bottomArgb) {
		float[] t = rgba(topArgb);
		float[] btm = rgba(bottomArgb);
		Batch b = batch(white);
		b.ensure(FLOATS_PER_VERTEX * 6);
		b.vert(x, y, 0f, 0f, t[0], t[1], t[2], t[3]);
		b.vert(x + w, y, 1f, 0f, t[0], t[1], t[2], t[3]);
		b.vert(x + w, y + h, 1f, 1f, btm[0], btm[1], btm[2], btm[3]);
		b.vert(x, y, 0f, 0f, t[0], t[1], t[2], t[3]);
		b.vert(x + w, y + h, 1f, 1f, btm[0], btm[1], btm[2], btm[3]);
		b.vert(x, y + h, 0f, 1f, btm[0], btm[1], btm[2], btm[3]);
	}

	public void rectOutline(float x, float y, float w, float h, float thickness, int argb) {
		rect(x, y, w, thickness, argb);
		rect(x, y + h - thickness, w, thickness, argb);
		rect(x, y + thickness, thickness, h - thickness * 2, argb);
		rect(x + w - thickness, y + thickness, thickness, h - thickness * 2, argb);
	}

	/** A classic beveled panel: dark border, lighter top/left edge, darker bottom/right edge. */
	public void panel(float x, float y, float w, float h, int fill, int border) {
		rect(x, y, w, h, border);
		rect(x + 2f, y + 2f, w - 4f, h - 4f, fill);
		rect(x + 2f, y + 2f, w - 4f, 2f, withAlpha(0xFFFFFFFF, 0.16f));
		rect(x + 2f, y + 2f, 2f, h - 4f, withAlpha(0xFFFFFFFF, 0.12f));
		rect(x + 2f, y + h - 4f, w - 4f, 2f, withAlpha(0xFF000000, 0.28f));
	}

	/** Draws a full texture tinted by {@code argb}. */
	public void image(Texture texture, float x, float y, float w, float h, int argb) {
		float[] c = rgba(argb);
		Batch b = batch(texture);
		b.ensure(FLOATS_PER_VERTEX * 6);
		b.vert(x, y, 0f, 0f, c[0], c[1], c[2], c[3]);
		b.vert(x + w, y, 1f, 0f, c[0], c[1], c[2], c[3]);
		b.vert(x + w, y + h, 1f, 1f, c[0], c[1], c[2], c[3]);
		b.vert(x, y, 0f, 0f, c[0], c[1], c[2], c[3]);
		b.vert(x + w, y + h, 1f, 1f, c[0], c[1], c[2], c[3]);
		b.vert(x, y + h, 0f, 1f, c[0], c[1], c[2], c[3]);
	}

	/** Draws a region of a texture given in 0..1 UV coordinates. */
	public void subImage(Texture texture, float x, float y, float w, float h,
		float u0, float v0, float u1, float v1, int argb) {
		float[] c = rgba(argb);
		Batch b = batch(texture);
		b.ensure(FLOATS_PER_VERTEX * 6);
		b.vert(x, y, u0, v0, c[0], c[1], c[2], c[3]);
		b.vert(x + w, y, u1, v0, c[0], c[1], c[2], c[3]);
		b.vert(x + w, y + h, u1, v1, c[0], c[1], c[2], c[3]);
		b.vert(x, y, u0, v0, c[0], c[1], c[2], c[3]);
		b.vert(x + w, y + h, u1, v1, c[0], c[1], c[2], c[3]);
		b.vert(x, y + h, u0, v1, c[0], c[1], c[2], c[3]);
	}

	// ------------------------------------------------------------------
	// Text
	// ------------------------------------------------------------------

	/** Draws single- or multi-line text with the top-left corner at (x, y). */
	public void text(float x, float y, CharSequence text, int argb, float scale) {
		if (text == null || text.length() == 0) {
			return;
		}
		float[] c = rgba(argb);
		if (c[3] <= 0f) {
			return;
		}
		Texture atlas = font.atlas();
		Batch b = batch(atlas);
		float glyphW = font.cellW() * scale;
		float glyphH = font.cellH() * scale;
		float lineStep = font.lineHeight(scale);
		float lineX = x;
		float lineY = y;
		b.ensure(FLOATS_PER_VERTEX * 6 * text.length());
		for (int i = 0; i < text.length(); i++) {
			char ch = text.charAt(i);
			if (ch == '\n') {
				lineX = x;
				lineY += lineStep;
				continue;
			}
			if (ch == '\r') {
				continue;
			}
			if (ch == ' ') {
				lineX += font.advance() * scale;
				continue;
			}
			float u0 = font.u0(ch);
			float v0 = font.v0(ch);
			float u1 = font.u1(ch);
			float v1 = font.v1(ch);
			float x0 = Math.round(lineX);
			float y0 = Math.round(lineY);
			float x1 = x0 + glyphW;
			float y1 = y0 + glyphH;
			b.vert(x0, y0, u0, v0, c[0], c[1], c[2], c[3]);
			b.vert(x1, y0, u1, v0, c[0], c[1], c[2], c[3]);
			b.vert(x1, y1, u1, v1, c[0], c[1], c[2], c[3]);
			b.vert(x0, y0, u0, v0, c[0], c[1], c[2], c[3]);
			b.vert(x1, y1, u1, v1, c[0], c[1], c[2], c[3]);
			b.vert(x0, y1, u0, v1, c[0], c[1], c[2], c[3]);
			lineX += font.advance() * scale;
			// Re-fetch the batch in case another texture draw replaced it (not expected mid-text, kept safe).
		}
	}

	/** Draws text with a dark drop shadow for readability over 3D scenes. */
	public void textShadow(float x, float y, CharSequence text, int argb, float scale) {
		float off = Math.max(1f, Math.round(scale));
		text(x + off, y + off, text, withAlpha(0xFF000000, 0.72f), scale);
		text(x, y, text, argb, scale);
	}

	public void textCentered(float centerX, float y, CharSequence text, int argb, float scale) {
		text(centerX - textWidth(text, scale) * 0.5f, y, text, argb, scale);
	}

	public void textShadowCentered(float centerX, float y, CharSequence text, int argb, float scale) {
		textShadow(centerX - textWidth(text, scale) * 0.5f, y, text, argb, scale);
	}

	public void textRight(float rightX, float y, CharSequence text, int argb, float scale) {
		text(rightX - textWidth(text, scale), y, text, argb, scale);
	}

	public float textWidth(CharSequence text, float scale) {
		return font.textWidth(text, scale);
	}

	public float lineHeight(float scale) {
		return font.lineHeight(scale);
	}

	/** Wraps text into lines no wider than {@code maxWidth} pixels (breaks on words and newlines). */
	public java.util.List<String> wrap(CharSequence text, float maxWidth, float scale) {
		java.util.List<String> lines = new java.util.ArrayList<>();
		if (text == null) {
			return lines;
		}
		String[] paragraphs = text.toString().split("\n", -1);
		for (String paragraph : paragraphs) {
			if (paragraph.isEmpty()) {
				lines.add("");
				continue;
			}
			StringBuilder line = new StringBuilder();
			for (String word : paragraph.split(" ")) {
				String candidate = line.length() == 0 ? word : line + " " + word;
				if (textWidth(candidate, scale) <= maxWidth || line.length() == 0) {
					line.setLength(0);
					line.append(candidate);
					// Hard-break impossibly long words.
					while (line.length() > 1 && textWidth(line.toString(), scale) > maxWidth) {
						int cut = line.length() - 1;
						while (cut > 1 && textWidth(line.substring(0, cut), scale) > maxWidth) {
							cut--;
						}
						lines.add(line.substring(0, cut));
						line.delete(0, cut);
					}
				} else {
					lines.add(line.toString());
					line.setLength(0);
					line.append(word);
				}
			}
			lines.add(line.toString());
		}
		return lines;
	}

	@Override
	public void close() {
		if (closed) {
			return;
		}
		closed = true;
		for (Batch b : batches.values()) {
			b.dispose();
		}
		batches.clear();
		white.close();
		font.close();
		shader.close();
	}
}
