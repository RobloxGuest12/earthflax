package com.earthflax.game;

import com.earthflax.common.identity.AvatarConfig;
import com.earthflax.common.physics.PlayerBody;
import com.earthflax.common.player.PlayerSummary;
import com.earthflax.common.world.Brick;
import com.earthflax.common.world.SpawnPoint;
import com.earthflax.common.world.WorldData;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * A running game: either a local world or a connection to a dedicated server.
 * The rendering layer only talks to this interface, so single-player and
 * multiplayer share all HUD, building and input code.
 */
public interface GameSession extends AutoCloseable {

	enum Kind {
		SINGLEPLAYER, MULTIPLAYER
	}

	/** One line in the chat log. kind matches {@code Packet.ChatMessage.KIND_*}. */
	record ChatLine(String sender, String text, int kind, long timeMs) {
	}

	/** Gameplay state shared by the server (or derived locally in single-player). */
	record GameStateInfo(String gameMode, SpawnPoint respawn, String checkpoint) {
	}

	/** Read-only snapshot of connection and world information for the HUD. */
	record Status(Kind kind, String serverName, String motd, String worldName, String gameMode, String role,
		int pingMs, boolean connected, String disconnectReason, boolean kicked, boolean canBuild,
		String checkpoint, long connectedSeconds) {
	}

	Kind kind();

	/** The world, or null while a network session is still waiting for the first world download. */
	WorldData world();

	UUID localPlayerId();

	String localUsername();

	AvatarConfig localAvatar();

	/** Mutable kinematic state of the local player (feet centre). */
	PlayerBody body();

	/** Updates the local look angles; values are clamped by the implementation. */
	void look(float yaw, float pitch);

	/**
	 * Advances one rendered frame with world-space movement input (length <= 1).
	 * Runs fixed-step physics, sends network input and pumps incoming packets.
	 */
	void step(float frameDt, float moveX, float moveZ, boolean jump);

	/** Advances timers and networking without moving the local player (pause, chat). */
	void idle(float frameDt);

	void requestRespawn();

	void sendChat(String text);

	boolean canBuild();

	/** Places a brick (draft ids <= 0 are assigned by the world/server). */
	boolean placeBrick(Brick draft);

	boolean updateBrick(Brick brick);

	boolean deleteBrick(int id);

	/** Players in the session, including the local player. */
	List<PlayerSummary> players();

	/** Other players with interpolated render positions. */
	Collection<RemotePlayer> remotePlayers();

	List<ChatLine> chat();

	/** Drains pending feedback events ("place", "delete", "jump", "land", "hurt", "checkpoint", "chat", "saved", "disconnect"). */
	List<String> drainEvents();

	Status status();

	GameStateInfo gameState();

	/** Current time of day in hours (0..24) used for lighting. */
	float worldTime();

	/** Persists the world immediately when the session owns a save file. */
	void saveNow();

	@Override
	void close();
}
