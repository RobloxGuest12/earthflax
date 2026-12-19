package com.earthflax.networking;

import com.google.gson.Gson;

/**
 * UDP broadcast payload for LAN discovery. Servers send it periodically on
 * {@link com.earthflax.common.protocol.Protocol#DISCOVERY_PORT}; browsers
 * listen for a short window and collect announcements. Nothing leaves the
 * local network segment, and no central service is involved.
 */
public final class LanAnnouncement {

	public static final int VERSION = 1;
	private static final Gson GSON = new Gson();

	public int efx = VERSION;
	/** Unique id for this server run, used to de-duplicate loopback/broadcast copies. */
	public String id = "";
	public String name = "";
	public String description = "";
	public String motd = "";
	public int port = 27015;
	public int players = 0;
	public int maxPlayers = 20;
	public String gameMode = "sandbox";
	public String version = "";
	public String world = "";
	public int worldSize = 0;
	public boolean passwordRequired = false;
	public boolean whitelistOnly = false;
	public long uptimeSeconds = 0;

	public LanAnnouncement() {
	}

	public String toJson() {
		return GSON.toJson(this);
	}

	/** Parses an announcement, returning null for anything that is not a valid earthflax LAN packet. */
	public static LanAnnouncement parse(String json) {
		if (json == null || json.length() > 4096) {
			return null;
		}
		try {
			LanAnnouncement a = GSON.fromJson(json, LanAnnouncement.class);
			if (a == null || a.efx != VERSION || a.port < 1 || a.port > 65535 || a.name == null || a.name.isBlank()) {
				return null;
			}
			// Bound every field so a hostile LAN packet cannot bloat UI state.
			a.name = clip(a.name, 64);
			a.description = clip(a.description, 200);
			a.motd = clip(a.motd, 200);
			a.gameMode = clip(a.gameMode, 24);
			a.version = clip(a.version, 32);
			a.world = clip(a.world, 64);
			a.id = clip(a.id, 96);
			a.maxPlayers = Math.max(0, Math.min(200, a.maxPlayers));
			a.players = Math.max(0, Math.min(200, a.players));
			return a;
		} catch (RuntimeException e) {
			return null;
		}
	}

	private static String clip(String value, int max) {
		if (value == null) {
			return "";
		}
		String v = value.replace('\n', ' ').replace('\r', ' ').trim();
		return v.length() > max ? v.substring(0, max) : v;
	}

	/** Converts to a browser entry. {@code host} is the packet's source address. */
	public ServerStatus toStatus(String host) {
		String address = (host.contains(":") ? "[" + host + "]" : host) + ":" + port;
		return new ServerStatus(name, description, motd, address, address, players, maxPlayers, gameMode, version,
			world, worldSize, passwordRequired, whitelistOnly, uptimeSeconds, -1, true, "lan");
	}
}
