package com.earthflax.game;

import com.earthflax.common.identity.AvatarConfig;
import com.earthflax.common.identity.PlayerIdentity;
import com.earthflax.common.paths.EarthflaxPaths;
import com.earthflax.common.physics.PlayerBody;
import com.earthflax.common.physics.PlayerPhysics;
import com.earthflax.common.player.PlayerSummary;
import com.earthflax.common.player.ServerRole;
import com.earthflax.common.protocol.Packet;
import com.earthflax.common.world.Brick;
import com.earthflax.common.world.Checkpoint;
import com.earthflax.common.world.SpawnPoint;
import com.earthflax.common.world.WorldData;
import com.earthflax.common.world.WorldIO;
import com.earthflax.common.world.WorldTemplates;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Single-player session: runs the shared physics locally, resolves checkpoints
 * and the void, applies building edits directly and autosaves the world.
 */
public final class LocalSession implements GameSession {

	private static final float AUTOSAVE_SECONDS = 30f;
	private static final float FALL_VOID_Y = PlayerPhysics.VOID_Y;

	private final WorldData world;
	private final Path saveFile;
	private final UUID playerId;
	private final String username;
	private final AvatarConfig avatar;
	private final PlayerBody body;
	private final SpawnPoint spawn;
	private final List<PlayerSummary> players;
	private final List<ChatLine> chat = new ArrayList<>();
	private final ArrayDeque<String> events = new ArrayDeque<>();

	private SpawnPoint respawnPoint;
	private String checkpointName = "";
	private float timeOfDay;
	private float cycleMinutes;
	private float accumulator;
	private float saveTimer;
	private int savedRevision = -1;
	private boolean closed;

	private LocalSession(WorldData world, Path saveFile, PlayerIdentity identity, float cycleMinutes) {
		this.world = world;
		this.saveFile = saveFile;
		this.cycleMinutes = cycleMinutes;
		this.playerId = identity != null ? identity.playerId() : UUID.randomUUID();
		this.username = identity != null ? identity.username() : "Player";
		this.avatar = identity != null && identity.avatar() != null ? identity.avatar().copy() : new AvatarConfig();
		PlayerSummary self = new PlayerSummary(playerId, username, username, ServerRole.OWNER, avatar, true);
		this.players = List.of(self);
		this.spawn = world.spawn();
		this.respawnPoint = spawn;
		this.body = PlayerBody.atSpawn(spawn);
		this.timeOfDay = world.timeOfDay();
		this.savedRevision = world.revision();
		chat.add(new ChatLine("", "Playing locally in " + world.name() + " (" + world.brickCount() + " bricks).", Packet.ChatMessage.KIND_SYSTEM, System.currentTimeMillis()));
		chat.add(new ChatLine("", "Press B to build, T or Enter to chat, F1 for help.", Packet.ChatMessage.KIND_SYSTEM, System.currentTimeMillis()));
	}

	/**
	 * Opens a world for single-player: an existing .efworld file, a file in the
	 * worlds folder, or one of the built-in templates (which is then saved to
	 * the worlds folder).
	 */
	public static LocalSession open(EarthflaxPaths paths, String reference, PlayerIdentity identity, boolean noSave,
		float cycleMinutes) throws IOException {
		String ref = reference == null || reference.isBlank() ? WorldTemplates.BASEPLATE : reference.trim();
		WorldData world;
		Path file;
		Path direct = Paths.get(ref);
		if (Files.isRegularFile(direct)) {
			world = WorldIO.load(direct);
			file = direct.toAbsolutePath();
		} else {
			Path inWorlds = paths.worldsDir().resolve(ref.endsWith(".efworld") ? ref : ref + ".efworld");
			String lower = ref.toLowerCase(Locale.ROOT);
			if (lower.endsWith(".efworld")) {
				lower = lower.substring(0, lower.length() - ".efworld".length());
			}
			if (Files.isRegularFile(inWorlds)) {
				world = WorldIO.load(inWorlds);
				file = inWorlds;
			} else if (WorldTemplates.ALL.contains(lower)) {
				world = WorldTemplates.create(lower);
				file = paths.worldFile(lower);
				world.name(lower.substring(0, 1).toUpperCase(Locale.ROOT) + lower.substring(1));
			} else {
				throw new IOException("World not found: " + ref + " (looked for a file, a saved world, or a built-in template)");
			}
		}
		if (noSave) {
			file = null;
		}
		return new LocalSession(world, file, identity, cycleMinutes);
	}

	/** Wraps an already loaded world (used by tests and Studio playtest). */
	public static LocalSession of(WorldData world, Path saveFile, PlayerIdentity identity, float cycleMinutes) {
		return new LocalSession(world, saveFile, identity, cycleMinutes);
	}

	@Override
	public Kind kind() {
		return Kind.SINGLEPLAYER;
	}

	@Override
	public WorldData world() {
		return world;
	}

	@Override
	public UUID localPlayerId() {
		return playerId;
	}

	@Override
	public String localUsername() {
		return username;
	}

	@Override
	public AvatarConfig localAvatar() {
		return avatar;
	}

	@Override
	public PlayerBody body() {
		return body;
	}

	@Override
	public void look(float yaw, float pitch) {
		body.yaw = SpawnPoint.normalizeYaw(yaw);
		body.pitch = PlayerBody.clampPitch(pitch);
	}

	@Override
	public void step(float frameDt, float moveX, float moveZ, boolean jump) {
		if (closed) {
			return;
		}
		float dt = Math.max(0f, Math.min(0.1f, frameDt));
		if (cycleMinutes > 0f) {
			timeOfDay = (timeOfDay + dt * (24f / (cycleMinutes * 60f))) % 24f;
		}
		accumulator += dt;
		int steps = 0;
		while (accumulator >= PlayerPhysics.FIXED_DT && steps < 8) {
			accumulator -= PlayerPhysics.FIXED_DT;
			steps++;
			fixedStep(moveX, moveZ, jump);
		}
		if (steps == 8) {
			accumulator = 0f;
		}
		saveTimer += dt;
		if (saveFile != null && saveTimer >= AUTOSAVE_SECONDS && world.revision() != savedRevision) {
			saveTimer = 0f;
			saveNow();
		}
	}

	private void fixedStep(float moveX, float moveZ, boolean jump) {
		boolean wasOnGround = body.onGround;
		float prevVy = body.vy;
		PlayerPhysics.step(world, body, moveX, moveZ, jump, PlayerPhysics.FIXED_DT);
		if (jump && wasOnGround && body.vy > 0f) {
			events.add("jump");
		} else if (!wasOnGround && body.onGround && prevVy < -22f) {
			events.add("land");
		}
		// Checkpoints: same rule the dedicated server uses.
		for (Checkpoint cp : world.checkpoints()) {
			float dx = body.x - cp.x();
			float dz = body.z - cp.z();
			if (dx * dx + dz * dz <= 2.5f * 2.5f && Math.abs(body.y - cp.y()) <= 3f) {
				if (!cp.name().equals(checkpointName)) {
					checkpointName = cp.name();
					respawnPoint = new SpawnPoint(cp.x(), cp.y(), cp.z(), body.yaw);
					chat.add(new ChatLine("", "Checkpoint reached: " + cp.name(), Packet.ChatMessage.KIND_SYSTEM, System.currentTimeMillis()));
					events.add("checkpoint");
				}
				break;
			}
		}
		if (body.y < FALL_VOID_Y) {
			body.teleport(respawnPoint.x(), respawnPoint.y(), respawnPoint.z(), body.yaw, body.pitch);
			String where = checkpointName.isEmpty() ? "the spawn point" : checkpointName;
			chat.add(new ChatLine("", "You fell out of the world and were teleported to " + where + ".", Packet.ChatMessage.KIND_SYSTEM, System.currentTimeMillis()));
			events.add("hurt");
		}
	}

	@Override
	public void idle(float frameDt) {
		// Single-player has nothing to simulate while paused or typing.
	}

	@Override
	public void requestRespawn() {
		body.teleport(respawnPoint.x(), respawnPoint.y(), respawnPoint.z(), respawnPoint.yaw(), 0f);
		events.add("checkpoint");
	}

	@Override
	public void sendChat(String raw) {
		String text = raw == null ? "" : raw.trim();
		if (text.isEmpty()) {
			return;
		}
		if (text.length() > 256) {
			text = text.substring(0, 256);
		}
		if (text.startsWith("/")) {
			runCommand(text);
			return;
		}
		chat.add(new ChatLine(username, text, Packet.ChatMessage.KIND_PLAYER, System.currentTimeMillis()));
	}

	private void runCommand(String line) {
		String[] parts = line.substring(1).trim().split("\\s+");
		String cmd = parts.length == 0 ? "" : parts[0].toLowerCase(Locale.ROOT);
		long now = System.currentTimeMillis();
		switch (cmd) {
			case "help" -> {
				system("Commands: /help, /respawn, /spawn, /time <hour>, /tp <x> <y> <z>, /clear");
				system("Local play: B build mode, T chat, F1 help.");
			}
			case "respawn" -> {
				requestRespawn();
				system("Respawned at " + (checkpointName.isEmpty() ? "spawn" : checkpointName) + ".");
			}
			case "spawn" -> {
				checkpointName = "";
				respawnPoint = spawn;
				body.teleport(spawn.x(), spawn.y(), spawn.z(), spawn.yaw(), 0f);
				system("Returned to the spawn point.");
			}
			case "time" -> {
				if (parts.length < 2) {
					system("Usage: /time <hour 0-24> (now " + String.format(Locale.ROOT, "%.1f", timeOfDay) + ")");
				} else {
					try {
						timeOfDay = ((Float.parseFloat(parts[1]) % 24f) + 24f) % 24f;
						system("Time set to " + String.format(Locale.ROOT, "%.1f", timeOfDay) + ".");
					} catch (NumberFormatException e) {
						system("Usage: /time <hour 0-24>");
					}
				}
			}
			case "tp" -> {
				if (parts.length < 4) {
					system("Usage: /tp <x> <y> <z>");
				} else {
					try {
						float x = Float.parseFloat(parts[1]);
						float y = Float.parseFloat(parts[2]);
						float z = Float.parseFloat(parts[3]);
						if (!world.validPosition(x, y, z)) {
							system("That position is outside the buildable area.");
						} else {
							body.teleport(x, y, z, body.yaw, body.pitch);
							system("Teleported.");
						}
					} catch (NumberFormatException e) {
						system("Usage: /tp <x> <y> <z>");
					}
				}
			}
			case "clear" -> chat.clear();
			default -> system("Unknown command: /" + cmd + " (try /help)");
		}
	}

	private void system(String text) {
		chat.add(new ChatLine("", text, Packet.ChatMessage.KIND_SYSTEM, System.currentTimeMillis()));
	}

	@Override
	public boolean canBuild() {
		return true;
	}

	@Override
	public boolean placeBrick(Brick draft) {
		if (closed || draft == null) {
			return false;
		}
		try {
			world.addBrick(draft);
			events.add("place");
			return true;
		} catch (IllegalArgumentException e) {
			system("Could not place brick: " + e.getMessage());
			return false;
		}
	}

	@Override
	public boolean updateBrick(Brick brick) {
		if (closed || brick == null) {
			return false;
		}
		try {
			world.updateBrick(brick);
			events.add("place");
			return true;
		} catch (IllegalArgumentException e) {
			system("Could not edit brick: " + e.getMessage());
			return false;
		}
	}

	@Override
	public boolean deleteBrick(int id) {
		if (closed) {
			return false;
		}
		Brick removed = world.removeBrick(id);
		if (removed == null) {
			return false;
		}
		events.add("delete");
		return true;
	}

	@Override
	public List<PlayerSummary> players() {
		return players;
	}

	@Override
	public Collection<RemotePlayer> remotePlayers() {
		return List.of();
	}

	@Override
	public List<ChatLine> chat() {
		return chat;
	}

	@Override
	public List<String> drainEvents() {
		List<String> out = new ArrayList<>(events);
		events.clear();
		return out;
	}

	@Override
	public Status status() {
		return new Status(Kind.SINGLEPLAYER, "Local World", "Single-player", world.name(), "sandbox", "Owner",
			-1, true, "", false, true, checkpointName, 0L);
	}

	@Override
	public GameStateInfo gameState() {
		return new GameStateInfo("sandbox", respawnPoint, checkpointName);
	}

	@Override
	public float worldTime() {
		return timeOfDay;
	}

	@Override
	public void saveNow() {
		if (saveFile == null) {
			return;
		}
		// Store the progressed time of day along with the bricks.
		if (Math.abs(world.timeOfDay() - timeOfDay) > 0.001f) {
			world.timeOfDay(timeOfDay);
		}
		try {
			if (saveFile.getParent() != null) {
				Files.createDirectories(saveFile.getParent());
			}
			WorldIO.save(saveFile, world);
			savedRevision = world.revision();
			events.add("saved");
		} catch (IOException | RuntimeException e) {
			system("Could not save world: " + e.getMessage());
		}
	}

	@Override
	public void close() {
		if (closed) {
			return;
		}
		closed = true;
		if (saveFile != null) {
			saveNow();
		}
	}
}
