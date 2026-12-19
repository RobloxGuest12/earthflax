package com.earthflax.common.protocol;

/** Wire protocol constants shared by clients, servers and tools. */
public final class Protocol {

	/** Application version advertised in status responses. */
	public static final String VERSION = "0.1.0";
	public static final String SERVER_SOFTWARE = "earthflax " + VERSION;

	/** Protocol revision; peers with a different number are rejected. */
	public static final int PROTOCOL_VERSION = 1;

	/** Frame magic "EFX1" (earthflax protocol v1). */
	public static final int MAGIC = 0x45465831;

	public static final int DEFAULT_PORT = 27015;
	/** UDP port used for optional LAN discovery broadcasts. */
	public static final int DISCOVERY_PORT = 27016;

	/** Hard cap for one frame. Anything larger is treated as a malformed packet. */
	public static final int MAX_FRAME_BYTES = 12 * 1024 * 1024;
	public static final int MAX_WORLD_BYTES = 10 * 1024 * 1024;
	public static final int MAX_CREDENTIAL_BYTES = 4096;
	public static final int MAX_CHAT_CHARS = 256;
	public static final int MAX_REASON_CHARS = 256;
	public static final int MAX_STRING_CHARS = 512;
	public static final int MAX_PLAYERS_IN_LIST = 256;
	public static final int MAX_CHECKPOINTS_IN_LIST = 64;

	/** Server network ticks per second (physics runs at 3x this rate). */
	public static final int TICK_RATE = 20;
	public static final int PHYSICS_STEPS_PER_TICK = 3;
	public static final int MAX_PLAYERS_CAP = 200;

	/** Seconds of silence after which an idle connection is dropped by the server. */
	public static final int IDLE_TIMEOUT_SECONDS = 30;
	/** How often clients send keep-alive pings. */
	public static final int PING_INTERVAL_MILLIS = 2000;

	public static final String REJECT_VERSION = "VERSION";
	public static final String REJECT_PASSWORD = "PASSWORD";
	public static final String REJECT_BANNED = "BANNED";
	public static final String REJECT_WHITELIST = "WHITELIST";
	public static final String REJECT_FULL = "FULL";
	public static final String REJECT_NAME_TAKEN = "NAME_TAKEN";
	public static final String REJECT_BAD_IDENTITY = "BAD_IDENTITY";
	public static final String REJECT_BAD_USERNAME = "BAD_USERNAME";
	public static final String REJECT_TIMEOUT = "TIMEOUT";
	public static final String REJECT_SERVER_FULL = "SERVER_FULL";
	public static final String REJECT_REASON_LABEL = "REJECT";

	private Protocol() {
	}
}
