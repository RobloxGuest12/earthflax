package com.earthflax.server.hoster;

import java.util.Locale;

/** Naming rules for server profile folders. */
final class ServerProfiles {

	private ServerProfiles() {
	}

	/** Turns a display name into a safe folder id: lowercase letters, digits and dashes. */
	static String slugify(String name) {
		if (name == null) {
			return "server";
		}
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < name.length() && sb.length() < 32; i++) {
			char c = Character.toLowerCase(name.charAt(i));
			if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
				sb.append(c);
			} else if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '-') {
				sb.append('-');
			}
		}
		while (sb.length() > 0 && sb.charAt(sb.length() - 1) == '-') {
			sb.setLength(sb.length() - 1);
		}
		return sb.length() == 0 ? "server" : sb.toString();
	}

	/** Folder ids never contain path separators or traversal. */
	static boolean isValidId(String id) {
		if (id == null || id.isEmpty() || id.length() > 48) {
			return false;
		}
		String lower = id.toLowerCase(Locale.ROOT);
		if (lower.equals(".") || lower.equals("..") || lower.contains("..")) {
			return false;
		}
		for (int i = 0; i < id.length(); i++) {
			char c = id.charAt(i);
			boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_';
			if (!ok) {
				return false;
			}
		}
		return true;
	}
}
