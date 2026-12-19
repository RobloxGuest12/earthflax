package com.earthflax.engine;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * First-person or third-person camera. Yaw 0 looks toward -Z, yaw 90 toward
 * +X, positive pitch looks up (degrees), matching the shared player physics.
 */
public final class Camera {

	public final Vector3f position = new Vector3f(0f, 6f, 16f);
	public float yaw = 0f;
	public float pitch = 0f;
	/** Vertical field of view in degrees. */
	public float fov = 70f;
	public float aspect = 16f / 9f;
	public float near = 0.1f;
	public float far = 700f;

	private final Matrix4f projection = new Matrix4f();
	private final Matrix4f view = new Matrix4f();
	private final Matrix4f viewProjection = new Matrix4f();
	private final Matrix4f inverseViewProjection = new Matrix4f();

	/** Unit vector the camera looks along. */
	public Vector3f forward() {
		double y = Math.toRadians(yaw);
		double p = Math.toRadians(pitch);
		return new Vector3f((float) (Math.sin(y) * Math.cos(p)), (float) Math.sin(p), (float) (-Math.cos(y) * Math.cos(p)));
	}

	/** Unit vector pointing to the camera's right. */
	public Vector3f right() {
		double y = Math.toRadians(yaw);
		return new Vector3f((float) Math.cos(y), 0f, (float) Math.sin(y));
	}

	/** Recomputes the matrices from the current position/angles/aspect. */
	public void update() {
		projection.identity().perspective((float) Math.toRadians(fov), Math.max(0.01f, aspect), near, far);
		Vector3f forward = forward();
		Vector3f target = new Vector3f(position).add(forward);
		view.identity().lookAt(position, target, new Vector3f(0f, 1f, 0f));
		viewProjection.identity().set(projection).mul(view);
		inverseViewProjection.identity().set(viewProjection).invert();
	}

	public Matrix4f projection() {
		return projection;
	}

	public Matrix4f view() {
		return view;
	}

	public Matrix4f viewProjection() {
		return viewProjection;
	}

	public Matrix4f inverseViewProjection() {
		return inverseViewProjection;
	}

	/**
	 * Projects a world-space point to pixel coordinates (top-left origin).
	 *
	 * @return false when the point is behind the camera; {@code out} is untouched then
	 */
	public boolean worldToScreen(org.joml.Vector3fc world, float screenWidth, float screenHeight, Vector3f out) {
		float x = viewProjection.m00() * world.x() + viewProjection.m10() * world.y() + viewProjection.m20() * world.z() + viewProjection.m30();
		float y = viewProjection.m01() * world.x() + viewProjection.m11() * world.y() + viewProjection.m21() * world.z() + viewProjection.m31();
		float w = viewProjection.m03() * world.x() + viewProjection.m13() * world.y() + viewProjection.m23() * world.z() + viewProjection.m33();
		if (w <= 0.0001f) {
			return false;
		}
		float ndcX = x / w;
		float ndcY = y / w;
		out.set((ndcX * 0.5f + 0.5f) * screenWidth, (1f - (ndcY * 0.5f + 0.5f)) * screenHeight, w);
		return true;
	}
}
