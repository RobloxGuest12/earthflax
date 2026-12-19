package com.earthflax.engine;

import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/** Draws coloured wireframe boxes for brick selection, spawn points and Studio gizmos. */
public final class OutlineRenderer implements AutoCloseable {

	private final ShaderProgram shader;
	private final Mesh unitWireBox;
	private final Matrix4f model = new Matrix4f();
	private boolean active;

	public OutlineRenderer() {
		shader = ShaderProgram.fromResource("color");
		unitWireBox = buildWireBox();
	}

	public void begin(Camera camera) {
		active = true;
		GL11.glEnable(GL11.GL_DEPTH_TEST);
		GL11.glDepthFunc(GL11.GL_LEQUAL);
		GL11.glDepthMask(false);
		GL11.glDisable(GL11.GL_CULL_FACE);
		GL11.glEnable(GL11.GL_BLEND);
		GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
		shader.use();
		shader.set("uViewProjection", camera.viewProjection());
		// Core profiles often cap line width at 1.0 and raise GL_INVALID_VALUE above it, so keep the default.
	}

	/** Draws the edges of an axis-aligned box centred at (cx, cy, cz). */
	public void drawBox(float cx, float cy, float cz, float sx, float sy, float sz, int argb) {
		if (!active) {
			throw new IllegalStateException("call begin() first");
		}
		model.identity().translate(cx, cy, cz).scale(sx, sy, sz);
		float r = ((argb >> 16) & 0xFF) / 255f;
		float g = ((argb >> 8) & 0xFF) / 255f;
		float b = (argb & 0xFF) / 255f;
		float a = ((argb >>> 24) & 0xFF) / 255f;
		shader.set("uModel", model);
		shader.set("uColor", r, g, b, a);
		unitWireBox.draw();
	}

	public void end() {
		if (!active) {
			return;
		}
		active = false;
		GL11.glDepthMask(true);
		GL11.glDisable(GL11.GL_BLEND);
		GL20.glUseProgram(0);
	}

	private static Mesh buildWireBox() {
		MeshBuilder mb = new MeshBuilder(24);
		float h = 0.5f;
		float[][] corners = {
			{-h, -h, -h}, {-h, -h, h}, {-h, h, -h}, {-h, h, h},
			{h, -h, -h}, {h, -h, h}, {h, h, -h}, {h, h, h}
		};
		int[][] edges = {
			{0, 1}, {0, 2}, {0, 4}, {1, 3}, {1, 5}, {2, 3},
			{2, 6}, {3, 7}, {4, 5}, {4, 6}, {5, 7}, {6, 7}
		};
		for (int[] e : edges) {
			for (int end = 0; end < 2; end++) {
				float[] c = corners[e[end]];
				mb.vertex(c[0], c[1], c[2], 0f, 1f, 0f, 0f, 0f, 1f, 1f, 1f, 1f);
			}
		}
		return mb.buildLines();
	}

	@Override
	public void close() {
		unitWireBox.close();
		shader.close();
	}
}
