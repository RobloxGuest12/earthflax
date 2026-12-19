package com.earthflax.common.protocol;

import com.earthflax.common.identity.AvatarConfig;
import com.earthflax.common.player.PlayerState;
import com.earthflax.common.player.PlayerSummary;
import com.earthflax.common.player.ServerRole;
import com.earthflax.common.world.Brick;

import java.util.List;
import java.util.UUID;

/**
 * Every message exchanged between clients and servers. Packets are immutable
 * records so they can safely be queued between the network and game threads.
 */
public sealed interface Packet {

	PacketType type();

	// ------------------------------------------------------------------
	// Client -> server
	// ------------------------------------------------------------------

	record Hello(UUID playerId, String username, String password, AvatarConfig avatar, String credential,
		String clientVersion) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.HELLO;
		}
	}

	record StatusRequest() implements Packet {
		@Override
		public PacketType type() {
			return PacketType.STATUS_REQUEST;
		}
	}

	record Ping(long clientTimeNanos) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.PING;
		}
	}

	/** One physics-frame movement input. moveX/moveZ are world-space, length <= 1. */
	record Input(int seq, float moveX, float moveZ, boolean jump, float yaw, float pitch) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.INPUT;
		}
	}

	record Chat(String text) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.CHAT;
		}
	}

	record PlaceBrick(Brick brick) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.PLACE_BRICK;
		}
	}

	record UpdateBrick(Brick brick) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.UPDATE_BRICK;
		}
	}

	record DeleteBrick(int brickId) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.DELETE_BRICK;
		}
	}

	record Disconnect(String reason) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.DISCONNECT;
		}
	}

	record RequestWorld() implements Packet {
		@Override
		public PacketType type() {
			return PacketType.REQUEST_WORLD;
		}
	}

	record Respawn() implements Packet {
		@Override
		public PacketType type() {
			return PacketType.RESPAWN;
		}
	}

	record Report(String targetUsername, String reason) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.REPORT;
		}
	}

	record PlayerListRequest() implements Packet {
		@Override
		public PacketType type() {
			return PacketType.PLAYER_LIST_REQUEST;
		}
	}

	/** Sent right after HELLO_OK with the signed credential for this server, if the client has one. */
	record AuthCredential(String token) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.AUTH_CREDENTIAL;
		}
	}

	// ------------------------------------------------------------------
	// Server -> client
	// ------------------------------------------------------------------

	record HelloOk(UUID playerId, String serverName, String motd, String worldName, int worldSize, String gameMode,
		int tickRate, ServerRole role, String serverVersion, long serverTimeMs,
		String serverFingerprint) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.HELLO_OK;
		}
	}

	record HelloReject(String code, String message) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.HELLO_REJECT;
		}
	}

	record StatusResponse(String name, String motd, String description, int players, int maxPlayers,
		String gameMode, boolean passwordRequired, String serverVersion, String worldName, int worldSize,
		long uptimeSeconds, boolean whitelistOnly) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.STATUS_RESPONSE;
		}
	}

	record Pong(long clientTimeNanos, long serverTimeMs) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.PONG;
		}
	}

	record Snapshot(int tick, int ackSeq, List<PlayerState> players) implements Packet {
		public Snapshot {
			players = players == null ? List.of() : List.copyOf(players);
		}

		@Override
		public PacketType type() {
			return PacketType.SNAPSHOT;
		}
	}

	record PlayerJoin(PlayerSummary player) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.PLAYER_JOIN;
		}
	}

	record PlayerLeave(UUID playerId, String username, String reason) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.PLAYER_LEAVE;
		}
	}

	/** kind: 0 = player chat, 1 = system message, 2 = moderation notice. */
	record ChatMessage(UUID sender, String username, String text, int kind) implements Packet {
		public static final int KIND_PLAYER = 0;
		public static final int KIND_SYSTEM = 1;
		public static final int KIND_MODERATION = 2;

		public ChatMessage {
			text = text == null ? "" : text;
			username = username == null ? "" : username;
		}

		@Override
		public PacketType type() {
			return PacketType.CHAT_MESSAGE;
		}
	}

	record WorldDataPacket(int revision, String worldJson) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.WORLD_DATA;
		}
	}

	record BrickAdded(Brick brick, int revision) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.BRICK_ADDED;
		}
	}

	record BrickUpdated(Brick brick, int revision) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.BRICK_UPDATED;
		}
	}

	record BrickRemoved(int brickId, int revision) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.BRICK_REMOVED;
		}
	}

	record RoleChanged(UUID playerId, ServerRole role) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.ROLE_CHANGED;
		}
	}

	record Kicked(String reason) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.KICKED;
		}
	}

	/** A signed identity credential issued by a server to a trusted player. */
	record Credential(String token) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.CREDENTIAL;
		}
	}

	record Error(String message) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.ERROR;
		}
	}

	record PlayerTrusted(UUID playerId, boolean trusted) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.PLAYER_TRUSTED;
		}
	}

	record WorldSaved(long timeMs, int bricks) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.WORLD_SAVED;
		}
	}

	record PlayerList(List<PlayerSummary> players) implements Packet {
		public PlayerList {
			players = players == null ? List.of() : List.copyOf(players);
		}

		@Override
		public PacketType type() {
			return PacketType.PLAYER_LIST;
		}
	}

	/** Extensible JSON payload for game-mode specific state (scores, timers, progress). */
	record GameState(String json) implements Packet {
		@Override
		public PacketType type() {
			return PacketType.GAME_STATE;
		}
	}
}
