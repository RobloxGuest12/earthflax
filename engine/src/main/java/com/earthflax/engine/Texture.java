package com.earthflax.engine;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;

import java.nio.ByteBuffer;

/** A 2D RGBA texture. Pixels are packed 0xAARRGGBB integers (the same layout as BufferedImage.getRGB). */
public final class Texture implements AutoCloseable {

	private final int id;
	private final int width;
	private final int height;
	private final boolean repeat;
	private boolean closed;

	private Texture(int width, int height, int[] argb, boolean repeat, boolean pixelated) {
		if (argb.length != width * height) {
			throw new IllegalArgumentException("pixel array does not match " + width + "x" + height);
		}
		this.width = width;
		this.height = height;
		this.repeat = repeat;
		ByteBuffer buffer = ByteBuffer.allocateDirect(width * height * 4);
		for (int pixel : argb) {
			buffer.put((byte) ((pixel >> 16) & 0xFF));
			buffer.put((byte) ((pixel >> 8) & 0xFF));
			buffer.put((byte) (pixel & 0xFF));
			buffer.put((byte) ((pixel >>> 24) & 0xFF));
		}
		buffer.flip();

		this.id = GL11.glGenTextures();
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
		GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
		GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buffer);
		GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, repeat ? GL11.GL_REPEAT : GL12.GL_CLAMP_TO_EDGE);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, repeat ? GL11.GL_REPEAT : GL12.GL_CLAMP_TO_EDGE);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER,
			pixelated ? GL11.GL_NEAREST_MIPMAP_NEAREST : GL11.GL_NEAREST_MIPMAP_LINEAR);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
	}

	public static Texture create(int width, int height, int[] argb, boolean repeat) {
		return new Texture(width, height, argb, repeat, false);
	}

	/** Creates a texture with nearest filtering (good for UI and fonts). */
	public static Texture createPixelated(int width, int height, int[] argb, boolean repeat) {
		return new Texture(width, height, argb, repeat, true);
	}

	/** Creates a 1x1 white texture (multiplies vertex colors in the shader). */
	public static Texture white() {
		return new Texture(1, 1, new int[] {0xFFFFFFFF}, false, true);
	}

	/** Creates a solid colour texture. */
	public static Texture solid(int argb) {
		return new Texture(1, 1, new int[] {argb}, false, true);
	}

	public void bind(int unit) {
		GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
	}

	public void bind() {
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
	}

	public int id() {
		return id;
	}

	public int width() {
		return width;
	}

	public int height() {
		return height;
	}

	public boolean repeats() {
		return repeat;
	}

	@Override
	public void close() {
		if (!closed) {
			closed = true;
			GL11.glDeleteTextures(id);
		}
	}
}
