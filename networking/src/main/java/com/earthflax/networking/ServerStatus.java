package com.earthflax.networking;

import com.earthflax.common.networking.ServerAddress;

/**
 * Result of a server status query, used by the server browser, favorites and
 * the join screen. Immutable; empty strings instead of nulls make it safe to
 * pass straight to the UI.
 */
public record ServerStatus(String name, String description, String motd, String address, String resolvedAddress,
	int players, int maxPlayers, String gameMode, String serverVersion, String worldName, int worldSize,
	boolean passwordRequired, boolean whitelistOnly, long uptimeSeconds, int pingMs, boolean online,
	String source) {

	public ServerStatus {
		name = name == null ? "" : name;
		description = description == null ? "" : description;
		motd = motd == null ? "" : motd;
		address = address == null ? "" : address;
		resolvedAddress = resolvedAddress == null ? "" : resolvedAddress;
		gameMode = gameMode == null ? "sandbox" : gameMode;
		serverVersion = serverVersion == null ? "" : serverVersion;
		worldName = worldName == null ? "" : worldName;
		source = source == null ? "direct" : source;
	}

	public ServerStatus withSource(String newSource) {
		return new ServerStatus(name, description, motd, address, resolvedAddress, players, maxPlayers, gameMode,
			serverVersion, worldName, worldSize, passwordRequired, whitelistOnly, uptimeSeconds, pingMs, online,
			newSource);
	}

	public ServerStatus withPing(int newPingMs) {
		return new ServerStatus(name, description, motd, address, resolvedAddress, players, maxPlayers, gameMode,
			serverVersion, worldName, worldSize, passwordRequired, whitelistOnly, uptimeSeconds, newPingMs,
			online, source);
	}

	public ServerStatus withOnline(boolean nowOnline) {
		return new ServerStatus(name, description, motd, address, resolvedAddress, players, maxPlayers, gameMode,
			serverVersion, worldName, worldSize, passwordRequired, whitelistOnly, uptimeSeconds, pingMs,
			nowOnline, source);
	}

	/** Placeholder entry for an offline favorite/recent server that could not be reached. */
	public static ServerStatus offline(ServerAddress address, String source, String label) {
		return new ServerStatus(label == null || label.isBlank() ? address.toConnectionTarget() : label, "", "",
			address.toConnectionTarget(), "", 0, 0, "", "", "", 0, false, false, 0, -1, false, source);
	}

	public boolean full() {
		return maxPlayers > 0 && players >= maxPlayers;
	}

	/** One-line summary used in terminal lists. */
	public String summary() {
		if (!online) {
			return name + "  [OFFLINE]  " + address;
		}
		return name + "  [" + players + "/" + maxPlayers + "]  " + gameMode + "  " + pingMs + "ms  " + address;
	}
}
