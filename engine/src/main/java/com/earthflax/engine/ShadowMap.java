package com.earthflax.engine;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;

import java.nio.ByteBuffer;

/**
 * A single 2048x2048 shadow map rendered from an orthographic light camera
 * that follows the player. Kept deliberately simple: one cascade covers the
 * area around the camera where shadows are clearly visible.
 */
public final class ShadowMap implements AutoCloseable {

	public static final int SIZE = 2048;
	/** Half extent of the light's orthographic box around the focus point, in studs. */
	public static final float EXTENT = 96f;

	private final int fbo;
	private final int depthTexture;
	private final Matrix4f lightViewProjection = new Matrix4f();
	private final Matrix4f lightView = new Matrix4f();
	private final Matrix4f lightProjection = new Matrix4f();
	private boolean closed;
	private int savedFbo;
	private int savedViewportW = 1;
	private int savedViewportH = 1;

	public ShadowMap() {
		depthTexture = GL11.glGenTextures();
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, depthTexture);
		GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_DEPTH_COMPONENT24, SIZE, SIZE, 0,
			GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, (ByteBuffer) null);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL13.GL_CLAMP_TO_BORDER);
		GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL13.GL_CLAMP_TO_BORDER);
		GL11.glTexParameterfv(GL11.GL_TEXTURE_2D, GL13.GL_TEXTURE_BORDER_COLOR, new float[] {1f, 1f, 1f, 1f});
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);

		fbo = GL30.glGenFramebuffers();
		GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
		GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, depthTexture, 0);
		GL11.glDrawBuffer(GL11.GL_NONE);
		GL11.glReadBuffer(GL11.GL_NONE);
		int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
		GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0);
		if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
			close();
			throw new IllegalStateException("shadow framebuffer is incomplete: 0x" + Integer.toHexString(status));
		}
	}

	/**
	 * Binds the shadow framebuffer, clears depth and computes the light
	 * matrices for this frame. Call {@link #end()} when the depth pass is done.
	 *
	 * @param focus       world-space point the shadow map is centred on (usually just ahead of the camera)
	 * @param towardLight unit vector pointing from the scene toward the sun/moon
	 */
	public void begin(Vector3fc focus, Vector3fc towardLight) {
		// Snap the focus to the world grid so the shadow texels do not swim while walking.
		float fx = Math.round(focus.x() / 2f) * 2f;
		float fz = Math.round(focus.z() / 2f) * 2f;
		Vector3f center = new Vector3f(fx, focus.y(), fz);
		Vector3f light = new Vector3f(towardLight).normalize();
		Vector3f eye = new Vector3f(light).mul(180f).add(center);
		Vector3f up = Math.abs(light.y) > 0.98f ? new Vector3f(0f, 0f, 1f) : new Vector3f(0f, 1f, 0f);
		lightView.identity().lookAt(eye, center, up);
		lightProjection.identity().ortho(-EXTENT, EXTENT, -EXTENT, EXTENT, 1f, 420f);
		lightViewProjection.identity().set(lightProjection).mul(lightView);

		int[] viewport = new int[4];
		GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
		savedViewportW = viewport[2];
		savedViewportH = viewport[3];
		savedFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);

		GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
		GL11.glViewport(0, 0, SIZE, SIZE);
		GL11.glEnable(GL11.GL_DEPTH_TEST);
		GL11.glDepthFunc(GL11.GL_LESS);
		GL11.glDepthMask(true);
		GL11.glColorMask(false, false, false, false);
		GL11.glDisable(GL11.GL_BLEND);
		GL11.glDisable(GL11.GL_CULL_FACE);
		GL11.glClear(GL11.GL_DEPTH_BUFFER_BIT);
	}

	/** Restores the previously bound framebuffer, viewport and colour mask. */
	public void end() {
		GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, savedFbo);
		GL11.glViewport(0, 0, savedViewportW, savedViewportH);
		GL11.glColorMask(true, true, true, true);
		GL11.glDepthFunc(GL11.GL_LEQUAL);
	}

	/** Matrix that transforms world space into the shadow map's clip space. */
	public Matrix4f lightViewProjection() {
		return lightViewProjection;
	}

	public int depthTexture() {
		return depthTexture;
	}

	/** Size of one shadow map texel in UV units (for PCF sampling). */
	public float texelSize() {
		return 1f / SIZE;
	}

	@Override
	public void close() {
		if (closed) {
			return;
		}
		closed = true;
		GL30.glDeleteFramebuffers(fbo);
		GL11.glDeleteTextures(depthTexture);
	}
}
