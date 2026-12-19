package com.earthflax.common.protocol;

/**
 * earthflax wire protocol packet types. Ids 1..19 are client-to-server,
 * 20..49 are server-to-client. Every packet travels inside a framed binary
 * message: [MAGIC][length][typeId][payload].
 */
public enum PacketType {

	// Client -> server
	HELLO(1),
	STATUS_REQUEST(2),
	PING(3),
	INPUT(4),
	CHAT(5),
	PLACE_BRICK(6),
	UPDATE_BRICK(7),
	DELETE_BRICK(8),
	DISCONNECT(10),
	REQUEST_WORLD(11),
	RESPAWN(12),
	REPORT(13),
	PLAYER_LIST_REQUEST(14),
	AUTH_CREDENTIAL(15),

	// Server -> client
	HELLO_OK(20),
	HELLO_REJECT(21),
	STATUS_RESPONSE(22),
	PONG(23),
	SNAPSHOT(24),
	PLAYER_JOIN(25),
	PLAYER_LEAVE(26),
	CHAT_MESSAGE(27),
	WORLD_DATA(28),
	BRICK_ADDED(29),
	BRICK_UPDATED(30),
	BRICK_REMOVED(31),
	ROLE_CHANGED(32),
	KICKED(33),
	CREDENTIAL(34),
	ERROR(35),
	PLAYER_TRUSTED(36),
	WORLD_SAVED(37),
	PLAYER_LIST(38),
	GAME_STATE(39);

	private final int id;

	PacketType(int id) {
		this.id = id;
	}

	public int id() {
		return id;
	}

	public boolean fromClient() {
		return id < 20;
	}

	public static PacketType fromId(int id) {
		for (PacketType t : values()) {
			if (t.id == id) {
				return t;
			}
		}
		return null;
	}
}
