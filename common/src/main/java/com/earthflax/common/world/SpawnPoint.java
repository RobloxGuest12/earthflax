package com.earthflax.common.world;

/** Where players appear when they join or respawn. Coordinates are feet position in studs. */
public record SpawnPoint(float x, float y, float z, float yaw) {

	public SpawnPoint {
		yaw = normalizeYaw(yaw);
	}

	/** Normalizes an angle in degrees into [0, 360). */
	public static float normalizeYaw(float yaw) {
		float y = yaw % 360f;
		if (y < 0) {
			y += 360f;
		}
		return y == 0f ? 0f : y;
	}
}
