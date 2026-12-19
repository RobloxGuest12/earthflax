package com.earthflax.common.identity;

import java.util.List;

/**
 * Username rules shared by the CLI, identity storage and servers.
 *
 * <p>Usernames are local display names, not cryptographic credentials. They
 * must be unique per server (the server enforces that), but the format rules
 * here are what every earthflax component applies to a freshly chosen name.
 */
public final class UsernameValidation {

	public static final int MIN_LENGTH = 3;
	public static final int MAX_LENGTH = 20;

	/** Names that are reserved for system features and cannot be claimed. */
	public static final List<String> RESERVED = List.of(
		"system", "admin", "owner", "moderator", "guest",
		"host", "earthflax", "server", "null", "none", "help");

	private UsernameValidation() {
	}

	/** @return null when valid, otherwise a human-readable error message. */
	public static String check(String username) {
		if (username == null) {
			return "username cannot be empty";
		}
		String name = username.trim();
		if (name.isEmpty()) {
			return "username cannot be empty";
		}
		if (name.length() < MIN_LENGTH) {
			return "username must be at least " + MIN_LENGTH + " characters";
		}
		if (name.length() > MAX_LENGTH) {
			return "username must be at most " + MAX_LENGTH + " characters";
		}
		if (!name.matches("[A-Za-z0-9_]+")) {
			return "username may only contain letters, digits and '_'";
		}
		if (Character.isDigit(name.charAt(0))) {
			return "username must not start with a digit";
		}
		if (RESERVED.contains(name.toLowerCase())) {
			return "'" + name + "' is a reserved name";
		}
		return null;
	}

	public static boolean isValid(String username) {
		return check(username) == null;
	}
}
