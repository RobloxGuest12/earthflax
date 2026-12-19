package com.earthflax.common.player;

import java.util.Locale;

/**
 * Server-side permission roles, ordered from most to least powerful.
 * Every permission decision is made by the server using these rules; the
 * client only ever displays what the server tells it.
 */
public enum ServerRole {

	OWNER(4, "Owner"),
	ADMINISTRATOR(3, "Administrator"),
	MODERATOR(2, "Moderator"),
	PLAYER(1, "Player"),
	GUEST(0, "Guest");

	private final int level;
	private final String displayName;

	ServerRole(int level, String displayName) {
		this.level = level;
		this.displayName = displayName;
	}

	public int level() {
		return level;
	}

	public String displayName() {
		return displayName;
	}

	public boolean atLeast(ServerRole other) {
		return level >= other.level;
	}

	/** Players and above may place, edit and delete bricks. */
	public boolean canBuild() {
		return atLeast(PLAYER);
	}

	/** Players and above may send chat messages. */
	public boolean canChat() {
		return atLeast(PLAYER);
	}

	public boolean canKick() {
		return atLeast(MODERATOR);
	}

	public boolean canBan() {
		return atLeast(MODERATOR);
	}

	public boolean canMute() {
		return atLeast(MODERATOR);
	}

	public boolean canViewModerationInfo() {
		return atLeast(MODERATOR);
	}

	public boolean canChangeRoles() {
		return atLeast(ADMINISTRATOR);
	}

	/** May this role change server settings / manage the world at runtime? */
	public boolean canConfigureServer() {
		return atLeast(ADMINISTRATOR);
	}

	/** Strictly higher roles may moderate lower ones (an admin cannot kick another admin). */
	public boolean outranks(ServerRole target) {
		return level > target.level;
	}

	/**
	 * Whether {@code actor} may change {@code target} to {@code newRole}.
	 * Requires the role-change permission, strictly higher rank than the
	 * target, and the new role must be below the actor (nobody can create an
	 * equal or higher role, and the Owner role can never be granted remotely).
	 */
	public static boolean canAssign(ServerRole actor, ServerRole target, ServerRole newRole) {
		if (actor == null || target == null || newRole == null) {
			return false;
		}
		if (newRole == OWNER || target == OWNER) {
			return false;
		}
		return actor.canChangeRoles() && actor.outranks(target) && actor.outranks(newRole);
	}

	public static ServerRole fromName(String name) {
		if (name == null) {
			return PLAYER;
		}
		String normalized = name.trim().toUpperCase(Locale.ROOT);
		for (ServerRole role : values()) {
			if (role.name().equals(normalized)) {
				return role;
			}
		}
		return switch (normalized) {
			case "ADMIN" -> ADMINISTRATOR;
			case "MOD" -> MODERATOR;
			default -> PLAYER;
		};
	}
}
