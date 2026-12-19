package com.earthflax.common.physics;

import com.earthflax.common.world.SpawnPoint;

/**
 * Mutable kinematic state of one player character. The position is the feet
 * centre; the collision box is 2 x 5 x 2 studs (half-width 1, height 5).
 */
public final class PlayerBody {

	public float x;
	public float y;
	public float z;
	public float vx;
	public float vy;
	public float vz;
	/** Degrees; 0 looks toward -Z, 90 toward +X. */
	public float yaw;
	/** Degrees; positive looks up. */
	public float pitch;
	public boolean onGround;

	public PlayerBody() {
	}

	public static PlayerBody atSpawn(SpawnPoint spawn) {
		PlayerBody b = new PlayerBody();
		b.x = spawn.x();
		b.y = spawn.y();
		b.z = spawn.z();
		b.yaw = spawn.yaw();
		return b;
	}

	public void teleport(float nx, float ny, float nz, float nyaw, float npitch) {
		this.x = nx;
		this.y = ny;
		this.z = nz;
		this.vx = 0f;
		this.vy = 0f;
		this.vz = 0f;
		this.yaw = SpawnPoint.normalizeYaw(nyaw);
		this.pitch = clampPitch(npitch);
		this.onGround = false;
	}

	public void copyFrom(PlayerBody o) {
		this.x = o.x;
		this.y = o.y;
		this.z = o.z;
		this.vx = o.vx;
		this.vy = o.vy;
		this.vz = o.vz;
		this.yaw = o.yaw;
		this.pitch = o.pitch;
		this.onGround = o.onGround;
	}

	public PlayerBody copy() {
		PlayerBody c = new PlayerBody();
		c.copyFrom(this);
		return c;
	}

	public static float clampPitch(float pitch) {
		if (!Float.isFinite(pitch)) {
			return 0f;
		}
		return Math.max(-89f, Math.min(89f, pitch));
	}
}
