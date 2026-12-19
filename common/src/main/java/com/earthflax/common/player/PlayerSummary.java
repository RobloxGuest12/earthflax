package com.earthflax.common.player;

import com.earthflax.common.identity.AvatarConfig;

import java.util.UUID;

/**
 * Public view of a player as shared between client and server: identity plus
 * role and trust state. Never contains IP addresses or secrets.
 */
public record PlayerSummary(UUID playerId, String username, String displayName, ServerRole role,
	AvatarConfig avatar, boolean trusted) {

	public PlayerSummary {
		role = role == null ? ServerRole.PLAYER : role;
		avatar = avatar == null ? new AvatarConfig() : avatar.sanitized();
		displayName = displayName == null || displayName.isBlank() ? username : displayName;
	}

	public PlayerSummary withRole(ServerRole newRole) {
		return new PlayerSummary(playerId, username, displayName, newRole, avatar, trusted);
	}

	public PlayerSummary withTrusted(boolean value) {
		return new PlayerSummary(playerId, username, displayName, role, avatar, value);
	}
}
