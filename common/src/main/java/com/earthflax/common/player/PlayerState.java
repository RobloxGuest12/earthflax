package com.earthflax.common.player;

import java.util.UUID;

/**
 * Authoritative per-player state sent in server snapshots. Only the small
 * subset the client needs for rendering remote characters is transmitted.
 */
public record PlayerState(UUID playerId, float x, float y, float z, float yaw, float pitch, int flags) {

	public static final int FLAG_ON_GROUND = 1;
	public static final int FLAG_MOVING = 2;

	public PlayerState {
		yaw = normalizeYaw(yaw);
		if (pitch > 89f) {
			pitch = 89f;
		} else if (pitch < -89f) {
			pitch = -89f;
		}
	}

	public boolean onGround() {
		return (flags & FLAG_ON_GROUND) != 0;
	}

	public boolean moving() {
		return (flags & FLAG_MOVING) != 0;
	}

	public PlayerState withPosition(float nx, float ny, float nz, int nflags) {
		return new PlayerState(playerId, nx, ny, nz, yaw, pitch, nflags);
	}

	private static float normalizeYaw(float y) {
		if (!Float.isFinite(y)) {
			return 0f;
		}
		float v = y % 360f;
		if (v < 0f) {
			v += 360f;
		}
		return v;
	}
}
