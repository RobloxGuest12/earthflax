package com.earthflax.game;

import com.earthflax.common.identity.AvatarConfig;
import com.earthflax.common.player.PlayerState;
import com.earthflax.common.player.PlayerSummary;
import com.earthflax.common.player.ServerRole;
import org.joml.Vector3f;

import java.util.UUID;

/**
 * Another player as seen by the local client. Network snapshots only arrive a
 * few times per second, so render state is interpolated towards the latest
 * authoritative position.
 */
public final class RemotePlayer {

	public final UUID id;
	private String username;
	private String displayName;
	private AvatarConfig avatar;
	private ServerRole role;

	private float targetX;
	private float targetY;
	private float targetZ;
	private float targetYaw;
	private float targetPitch;
	private int flags;
	private boolean hasTarget;

	private final Vector3f position = new Vector3f();
	private float yaw;
	private float pitch;
	private float walkPhase;
	private boolean visible;

	public RemotePlayer(PlayerSummary summary) {
		this.id = summary.playerId();
		setSummary(summary);
	}

	public void setSummary(PlayerSummary summary) {
		this.username = summary.username();
		this.displayName = summary.displayName();
		this.avatar = summary.avatar().copy();
		this.role = summary.role();
	}

	public String username() {
		return username;
	}

	public String displayName() {
		return displayName;
	}

	public AvatarConfig avatar() {
		return avatar;
	}

	public ServerRole role() {
		return role;
	}

	public Vector3f position() {
		return position;
	}

	public float yaw() {
		return yaw;
	}

	public float pitch() {
		return pitch;
	}

	public float walkPhase() {
		return walkPhase;
	}

	public int flags() {
		return flags;
	}

	/** True once at least one snapshot position has been received. */
	public boolean visible() {
		return visible;
	}

	/** Applies an authoritative snapshot position (the first one snaps into place). */
	public void applyState(PlayerState state) {
		targetX = state.x();
		targetY = state.y();
		targetZ = state.z();
		targetYaw = state.yaw();
		targetPitch = state.pitch();
		flags = state.flags();
		hasTarget = true;
		if (!visible) {
			position.set(targetX, targetY, targetZ);
			yaw = targetYaw;
			pitch = targetPitch;
			visible = true;
		}
	}

	/** Smooths render state towards the latest snapshot. */
	public void update(float dt) {
		if (!visible || !hasTarget) {
			return;
		}
		float step = Math.max(0f, Math.min(0.1f, dt));
		float alpha = 1f - (float) Math.exp(-16f * step);
		float ox = position.x;
		float oy = position.y;
		float oz = position.z;
		position.x += (targetX - position.x) * alpha;
		position.y += (targetY - position.y) * alpha;
		position.z += (targetZ - position.z) * alpha;
		yaw = lerpAngle(yaw, targetYaw, alpha);
		pitch += (targetPitch - pitch) * alpha;
		float moved = (float) Math.sqrt((position.x - ox) * (position.x - ox)
			+ (position.y - oy) * (position.y - oy) + (position.z - oz) * (position.z - oz));
		if ((flags & PlayerState.FLAG_MOVING) != 0) {
			walkPhase += step * 9f + moved * 0.6f;
			if (walkPhase > 1000f) {
				walkPhase -= 1000f;
			}
		}
	}

	static float lerpAngle(float from, float to, float alpha) {
		float delta = ((to - from + 540f) % 360f) - 180f;
		float result = from + delta * alpha;
		result %= 360f;
		if (result < 0f) {
			result += 360f;
		}
		return result;
	}
}
