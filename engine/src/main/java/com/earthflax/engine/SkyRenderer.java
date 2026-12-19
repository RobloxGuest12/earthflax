package com.earthflax.engine;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/** Draws the gradient sky, sun/moon disk and stars as a full-screen triangle. */
public final class SkyRenderer implements AutoCloseable {

	private final ShaderProgram shader;
	private final int emptyVao;

	public SkyRenderer() {
		shader = ShaderProgram.fromResource("sky");
		emptyVao = GL30.glGenVertexArrays();
	}

	/**
	 * Renders the sky. Call after clearing the framebuffer and before the world.
	 * Restores depth writes and the depth function before returning.
	 */
	public void render(Camera camera, DayNightCycle.Lighting lighting) {
		GL11.glDisable(GL11.GL_CULL_FACE);
		GL11.glEnable(GL11.GL_DEPTH_TEST);
		GL11.glDepthFunc(GL11.GL_LEQUAL);
		GL11.glDepthMask(false);
		GL11.glDisable(GL11.GL_BLEND);

		shader.use();
		shader.set("uInverseViewProjection", camera.inverseViewProjection());
		shader.setVec3("uCameraPos", camera.position);
		shader.setVec3("uZenith", lighting.zenith());
		shader.setVec3("uHorizon", lighting.horizon());
		shader.setVec3("uLightDir", lighting.towardLight());
		shader.setVec3("uLightColor", lighting.lightColor());
		shader.set("uIsNight", lighting.night() ? 1 : 0);

		GL30.glBindVertexArray(emptyVao);
		GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
		GL30.glBindVertexArray(0);
		GL20.glUseProgram(0);

		GL11.glDepthMask(true);
		GL11.glDepthFunc(GL11.GL_LEQUAL);
	}

	@Override
	public void close() {
		shader.close();
		GL30.glDeleteVertexArrays(emptyVao);
	}
}
