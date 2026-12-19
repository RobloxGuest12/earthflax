package com.earthflax.engine;

import org.lwjgl.opengl.GL11;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

/** Captures the current OpenGL framebuffer (front buffer) into a PNG file. */
public final class Screenshot {

	private Screenshot() {
	}

	public static BufferedImage capture(int width, int height) {
		int w = Math.max(1, width);
		int h = Math.max(1, height);
		ByteBuffer pixels = ByteBuffer.allocateDirect(w * h * 4);
		GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
		GL11.glReadPixels(0, 0, w, h, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
		BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		int[] row = new int[w];
		for (int y = 0; y < h; y++) {
			int srcY = h - 1 - y;
			for (int x = 0; x < w; x++) {
				int o = (srcY * w + x) * 4;
				int r = pixels.get(o) & 0xFF;
				int g = pixels.get(o + 1) & 0xFF;
				int b = pixels.get(o + 2) & 0xFF;
				row[x] = (r << 16) | (g << 8) | b;
			}
			image.setRGB(0, y, w, 1, row, 0, w);
		}
		return image;
	}

	/** Reads pixels from the back buffer (call right after rendering, before swapping). */
	public static void saveBackBuffer(int width, int height, Path file) throws IOException {
		GL11.glReadBuffer(GL11.GL_BACK);
		BufferedImage image = capture(width, height);
		if (file.getParent() != null) {
			Files.createDirectories(file.getParent());
		}
		ImageIO.write(image, "png", file.toFile());
	}
}
