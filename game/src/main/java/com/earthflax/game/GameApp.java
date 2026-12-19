package com.earthflax.game;

import com.earthflax.common.identity.AvatarConfig;
import com.earthflax.common.identity.PlayerIdentity;
import com.earthflax.common.networking.ServerAddress;
import com.earthflax.common.paths.EarthflaxPaths;
import com.earthflax.common.physics.PlayerBody;
import com.earthflax.common.physics.PlayerPhysics;
import com.earthflax.common.player.PlayerState;
import com.earthflax.common.protocol.Protocol;
import com.earthflax.common.settings.PlayerSettings;
import com.earthflax.common.world.Brick;
import com.earthflax.common.world.Checkpoint;
import com.earthflax.common.world.Material;
import com.earthflax.common.world.SpawnPoint;
import com.earthflax.common.world.WorldData;
import com.earthflax.engine.AudioEngine;
import com.earthflax.engine.Camera;
import com.earthflax.engine.CharacterRenderer;
import com.earthflax.engine.Gl;
import com.earthflax.engine.Input;
import com.earthflax.engine.OutlineRenderer;
import com.earthflax.engine.RenderContext;
import com.earthflax.engine.Screenshot;
import com.earthflax.engine.SkyRenderer;
import com.earthflax.engine.UiRenderer;
import com.earthflax.engine.Window;
import com.earthflax.engine.WorldRenderer;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

import static org.lwjgl.glfw.GLFW.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * The interactive game client: owns the window, renderers, input handling,
 * build tools and HUD for both single-player and multiplayer sessions.
 */
public final class GameApp implements AutoCloseable {

	private static final float REACH = 150f;
	private static final float THIRD_PERSON_DISTANCE = 16f;

	private final GameOptions options;
	private final EarthflaxPaths paths;
	private final PlayerSettings settings;
	private final PlayerIdentity identity;
	private final Window window;
	private final AudioEngine audio;
	private final SkyRenderer sky;
	private final CharacterRenderer characters;
	private final OutlineRenderer outlines;
	private final UiRenderer ui;
	private final HudRenderer hud = new HudRenderer();
	private final Camera camera = new Camera();
	private final Vector3f tmp = new Vector3f();

	private GameSession session;
	private WorldRenderer worldRenderer;
	private WorldData renderedWorld;

	// UI state
	private boolean paused;
	private boolean showHelp;
	private boolean chatOpen;
	private final StringBuilder chatBuffer = new StringBuilder();
	private boolean showPlayerList;

	// Build state
	private boolean buildMode;
	private int shapeIndex = 1;
	private int colorIndex;
	private int currentColor = BuildTools.paletteColor(0);
	private String colorLabel = BuildTools.paletteName(0);
	private int materialIndex;
	private int draftRotation;
	private Raycast.Hit target;
	private Brick preview;
	private float placeCooldown;

	// Camera / animation
	private float pendingLookDx;
	private float pendingLookDy;
	private float localWalkPhase;
	private String lastTitle = "";

	// Feedback
	private String toast = "";
	private float toastTimer;
	private float hurtFlash;

	// Scripted smoke-test control
	private float scriptedForward;
	private float scriptedStrafe;
	private float scriptedLookDx;
	private float scriptedLookDy;
	private boolean scriptedJump;
	private int smokeFrame;
	private boolean leaveRequested;
	private int exitCode;
	private boolean closed;

	public GameApp(GameOptions options, EarthflaxPaths paths, PlayerSettings settings, PlayerIdentity identity) {
		this.options = options;
		this.paths = paths;
		this.settings = settings;
		this.identity = identity;
		this.window = Window.create("earthflax", options.width, options.height, !options.smoke);
		this.audio = new AudioEngine();
		this.audio.setEnabled(settings.sfxVolume() > 0 && !options.smoke);
		this.audio.setMasterGain(Math.max(0f, Math.min(1f, settings.sfxVolume() / 100f)));
		this.sky = new SkyRenderer();
		this.characters = new CharacterRenderer();
		this.outlines = new OutlineRenderer();
		this.ui = new UiRenderer();
		Gl.error("game init");
	}

	/** Replaces the active session (used at startup and after reconnecting). */
	public void setSession(GameSession newSession) {
		GameSession old = this.session;
		this.session = newSession;
		this.renderedWorld = null;
		this.paused = false;
		this.chatOpen = false;
		this.chatBuffer.setLength(0);
		this.showHelp = false;
		this.showPlayerList = false;
		this.buildMode = false;
		this.target = null;
		this.preview = null;
		this.localWalkPhase = 0f;
		this.smokeFrame = 0;
		this.leaveRequested = false;
		if (old != null && old != newSession) {
			old.close();
		}
	}

	public GameSession session() {
		return session;
	}

	public Camera camera() {
		return camera;
	}

	public Window window() {
		return window;
	}

	// ------------------------------------------------------------------
	// Main loop
	// ------------------------------------------------------------------

	/** Runs until the window closes; returns the process exit code. */
	public int run() {
		updateWindowTitle();
		long last = System.nanoTime();
		long netWaitDeadline = System.currentTimeMillis() + 15000;
		while (!window.shouldClose() && !leaveRequested) {
			window.pollEvents();
			if (options.smoke && session.kind() == GameSession.Kind.MULTIPLAYER && session.world() == null
				&& session.status().connected()) {
				// Automated network join: wait for the world download without consuming
				// scripted frames, showing the "joining server" overlay meanwhile.
				if (System.currentTimeMillis() > netWaitDeadline) {
					System.err.println("Network smoke test timed out waiting for the server world.");
					exitCode = 1;
					break;
				}
				session.idle(1f / 60f);
				renderFrame();
				window.swapBuffers();
				sleepQuietly(3);
				continue;
			}
			float dt;
			if (options.smoke) {
				dt = 1f / 60f;
			} else {
				long now = System.nanoTime();
				dt = (now - last) / 1e9f;
				last = now;
				if (dt > 0.1f) {
					dt = 0.1f;
				}
				if (dt < 0f) {
					dt = 0f;
				}
				handleRealInput();
			}
			update(dt);
			renderFrame();
			if (options.smoke) {
				// Give an authoritative server real time to answer scripted build/chat actions.
				sleepQuietly(session.kind() == GameSession.Kind.MULTIPLAYER ? 3 : 0);
			}
			if (options.smoke && smokeFrame >= options.smokeFrames) {
				if (options.screenshot != null) {
					try {
						Screenshot.saveBackBuffer(window.width(), window.height(), options.screenshot);
					} catch (IOException | RuntimeException e) {
						System.err.println("Could not save screenshot: " + e.getMessage());
						exitCode = 1;
					}
				}
				break;
			}
			if (pendingScreenshot) {
				pendingScreenshot = false;
				saveScreenshotNow();
			}
			window.swapBuffers();
		}
		return exitCode;
	}

	private static void sleepQuietly(long millis) {
		if (millis <= 0) {
			return;
		}
		try {
			Thread.sleep(millis);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	private boolean pendingScreenshot;

	// ------------------------------------------------------------------
	// Input
	// ------------------------------------------------------------------

	private void handleRealInput() {
		Input in = window.input();
		if (in.wasKeyPressed(GLFW_KEY_F5)) {
			pendingScreenshot = true;
		}
		if (!session.status().connected()) {
			handleDisconnectInput(in);
			return;
		}
		if (paused) {
			handlePauseInput(in);
			return;
		}
		if (showHelp) {
			if (in.wasKeyPressed(GLFW_KEY_F1) || in.wasKeyPressed(GLFW_KEY_ESCAPE)) {
				showHelp = false;
			}
			return;
		}
		if (chatOpen) {
			handleChatInput(in);
			return;
		}
		if (in.wasKeyPressed(GLFW_KEY_F1)) {
			showHelp = true;
			return;
		}
		if (in.wasKeyPressed(GLFW_KEY_ESCAPE)) {
			paused = true;
			chatBuffer.setLength(0);
			audio.playClick();
			return;
		}
		// Mouse look
		float sens = 0.05f + (settings.mouseSensitivity() / 100f) * 0.30f;
		pendingLookDx += in.mouseDeltaX() * sens;
		pendingLookDy += in.mouseDeltaY() * sens;

		// Chat openers
		if (in.wasKeyPressed(GLFW_KEY_ENTER) || in.wasKeyPressed(GLFW_KEY_KP_ENTER) || in.wasKeyPressed(GLFW_KEY_T)) {
			openChat("");
			return;
		}
		String typed = in.typed();
		int slash = typed.indexOf('/');
		if (slash >= 0) {
			openChat("/" + typed.substring(slash + 1));
			return;
		}
		if (in.wasKeyPressed(GLFW_KEY_V)) {
			toggleCameraMode();
		}
		if (in.wasKeyPressed(GLFW_KEY_B)) {
			toggleBuildMode();
		}
		if (buildMode) {
			handleBuildKeys(in);
		} else if (in.wasKeyPressed(GLFW_KEY_R)) {
			session.requestRespawn();
		}
	}

	private void handleChatInput(Input in) {
		if (in.wasKeyPressed(GLFW_KEY_ESCAPE)) {
			chatOpen = false;
			chatBuffer.setLength(0);
			return;
		}
		if (in.wasKeyPressed(GLFW_KEY_ENTER) || in.wasKeyPressed(GLFW_KEY_KP_ENTER)) {
			String text = chatBuffer.toString().trim();
			chatOpen = false;
			chatBuffer.setLength(0);
			if (!text.isEmpty()) {
				session.sendChat(text);
			}
			audio.playClick();
			return;
		}
		if (in.wasKeyPressed(GLFW_KEY_BACKSPACE)) {
			if (chatBuffer.length() > 0) {
				chatBuffer.deleteCharAt(chatBuffer.length() - 1);
			}
			return;
		}
		String typed = in.typed();
		for (int i = 0; i < typed.length(); i++) {
			char c = typed.charAt(i);
			if (c >= 32 && c != 127 && chatBuffer.length() < Protocol.MAX_CHAT_CHARS) {
				chatBuffer.append(c);
			}
		}
	}

	private void openChat(String prefix) {
		chatOpen = true;
		chatBuffer.setLength(0);
		chatBuffer.append(prefix);
		showHelp = false;
		audio.playClick();
	}

	private void handleBuildKeys(Input in) {
		Material[] mats = Material.values();
		for (int i = 0; i < 8 && i < mats.length; i++) {
			if (in.wasKeyPressed(GLFW_KEY_1 + i)) {
				setMaterial(i);
			}
		}
		if (in.wasKeyPressed(GLFW_KEY_C)) {
			setPalette((colorIndex + 1) % BuildTools.PALETTE.length);
		}
		boolean shift = in.isKeyDown(GLFW_KEY_LEFT_SHIFT) || in.isKeyDown(GLFW_KEY_RIGHT_SHIFT);
		if (in.wasKeyPressed(GLFW_KEY_LEFT_BRACKET)) {
			if (shift) {
				resizeTarget(0.8f);
			} else {
				cycleShape(-1);
			}
		}
		if (in.wasKeyPressed(GLFW_KEY_RIGHT_BRACKET)) {
			if (shift) {
				resizeTarget(1.25f);
			} else {
				cycleShape(1);
			}
		}
		if (in.wasKeyPressed(GLFW_KEY_MINUS)) {
			resizeTarget(0.8f);
		}
		if (in.wasKeyPressed(GLFW_KEY_EQUAL)) {
			resizeTarget(1.25f);
		}
		if (in.wasKeyPressed(GLFW_KEY_R)) {
			rotateTarget();
		}
		if (in.wasMousePressed(GLFW_MOUSE_BUTTON_RIGHT)) {
			deleteTarget();
		}
		if (in.wasMousePressed(GLFW_MOUSE_BUTTON_MIDDLE)) {
			pickTarget();
		}
	}

	private void handlePauseInput(Input in) {
		int fbw = window.width();
		int fbh = window.height();
		if (in.wasKeyPressed(GLFW_KEY_F1)) {
			showHelp = !showHelp;
			return;
		}
		if (in.wasKeyPressed(GLFW_KEY_ESCAPE)) {
			if (showHelp) {
				showHelp = false;
			} else {
				paused = false;
			}
			return;
		}
		if (showHelp) {
			if (in.wasKeyPressed(GLFW_KEY_ENTER) || in.wasKeyPressed(GLFW_KEY_Q)) {
				showHelp = false;
			}
			return;
		}
		if (in.wasKeyPressed(GLFW_KEY_ENTER) || in.wasKeyPressed(GLFW_KEY_KP_ENTER)) {
			paused = false;
			return;
		}
		if (in.wasKeyPressed(GLFW_KEY_Q)) {
			leaveRequested = true;
			window.requestClose();
			return;
		}
		if (in.wasMousePressed(GLFW_MOUSE_BUTTON_LEFT)) {
			float mx = in.mouseX();
			float my = in.mouseY();
			for (int i = 0; i < 3; i++) {
				if (HudRenderer.inside(HudRenderer.buttonRect(fbw, fbh, i, 3), mx, my)) {
					switch (i) {
						case 0 -> paused = false;
						case 1 -> showHelp = !showHelp;
						default -> {
							leaveRequested = true;
							window.requestClose();
						}
					}
					return;
				}
			}
		}
	}

	private void handleDisconnectInput(Input in) {
		GameSession.Status st = session.status();
		boolean kicked = st.kicked();
		int fbw = window.width();
		int fbh = window.height();
		if (in.wasKeyPressed(GLFW_KEY_ESCAPE) || in.wasKeyPressed(GLFW_KEY_Q)) {
			leaveRequested = true;
			window.requestClose();
			return;
		}
		if (!kicked && in.wasKeyPressed(GLFW_KEY_R)) {
			reconnect();
			return;
		}
		if (in.wasMousePressed(GLFW_MOUSE_BUTTON_LEFT)) {
			float mx = in.mouseX();
			float my = in.mouseY();
			int count = kicked ? 1 : 2;
			for (int i = 0; i < count; i++) {
				if (HudRenderer.inside(HudRenderer.buttonRect(fbw, fbh, i, count), mx, my)) {
					if (kicked || i == 1) {
						leaveRequested = true;
						window.requestClose();
					} else {
						reconnect();
					}
					return;
				}
			}
		}
	}

	/** Attempts to re-open the connection after a network session dropped. */
	private void reconnect() {
		if (session.kind() != GameSession.Kind.MULTIPLAYER || options.server == null) {
			return;
		}
		try {
			ServerAddress addr = ServerAddress.parse(options.server);
			int timeout = Math.max(1000, Math.min(60000, settings.connectTimeoutSeconds() * 1000));
			NetworkSession fresh = NetworkSession.connect(addr, identity, options.password, paths, timeout);
			setSession(fresh);
			showToast("Reconnected to " + addr.toConnectionTarget(), 2.5f);
		} catch (IOException | RuntimeException e) {
			showToast("Reconnect failed: " + friendlyMessage(e), 3.5f);
		}
	}

	private static String friendlyMessage(Throwable e) {
		String m = e.getMessage();
		return m == null || m.isBlank() ? e.getClass().getSimpleName() : m;
	}

	private void toggleCameraMode() {
		int mode = settings.cameraMode() == 0 ? 1 : 0;
		settings.setCameraMode(mode);
		try {
			settings.save();
		} catch (IOException ignored) {
			// Camera preference is not critical; keep playing with the new mode.
		}
		showToast(mode == 0 ? "First-person camera" : "Third-person camera", 1.2f);
		audio.playClick();
	}

	private void toggleBuildMode() {
		buildMode = !buildMode;
		if (buildMode) {
			audio.playClick();
			if (!session.canBuild()) {
				showToast("This server does not allow you to build.", 2.2f);
			}
		} else {
			target = null;
			preview = null;
			audio.playClick();
		}
	}

	private void setMaterial(int index) {
		Material[] mats = Material.values();
		materialIndex = Math.floorMod(index, mats.length);
		audio.play("move");
		refreshTarget();
	}

	private void setPalette(int index) {
		colorIndex = Math.floorMod(index, BuildTools.PALETTE.length);
		currentColor = BuildTools.paletteColor(colorIndex);
		colorLabel = BuildTools.paletteName(colorIndex);
		audio.play("move");
		refreshTarget();
	}

	private void cycleShape(int delta) {
		shapeIndex = Math.floorMod(shapeIndex + delta, BuildTools.SHAPES.size());
		audio.play("move");
		refreshTarget();
		showToast("Shape: " + BuildTools.SHAPES.get(shapeIndex).name(), 0.9f);
	}

	// ------------------------------------------------------------------
	// Build actions
	// ------------------------------------------------------------------

	private void refreshTarget() {
		WorldData w = session.world();
		if (w == null || !buildMode) {
			target = null;
			preview = null;
			return;
		}
		Vector3f f = camera.forward();
		target = Raycast.cast(w, camera.position.x, camera.position.y, camera.position.z, f.x, f.y, f.z, REACH);
		if (session.canBuild()) {
			Material[] mats = Material.values();
			preview = BuildTools.draft(w, target, settings.gridSnapSize(), BuildTools.SHAPES.get(shapeIndex), draftRotation,
				currentColor, mats[Math.floorMod(materialIndex, mats.length)]);
		} else {
			preview = null;
		}
	}

	private void placeAtTarget() {
		if (!buildMode) {
			return;
		}
		if (!session.canBuild()) {
			showToast("You do not have permission to build here.", 1.6f);
			audio.play("error");
			return;
		}
		refreshTarget();
		if (preview == null) {
			showToast("You cannot place a brick there.", 1.2f);
			audio.play("error");
			return;
		}
		session.placeBrick(preview);
	}

	private void deleteTarget() {
		refreshTarget();
		if (target == null || !target.isBrick()) {
			return;
		}
		if (!session.canBuild()) {
			showToast("You do not have permission to build here.", 1.6f);
			return;
		}
		session.deleteBrick(target.brick().id());
	}

	private void rotateTarget() {
		if (target != null && target.isBrick() && session.canBuild()) {
			Brick b = target.brick();
			Brick rotated = b.withRotation((b.rotation() + 1) & 3);
			if (BuildTools.valid(session.world(), rotated) && session.updateBrick(rotated)) {
				target = new Raycast.Hit(rotated, target.x(), target.y(), target.z(), target.nx(), target.ny(), target.nz(), target.dist());
				audio.play("move");
			}
		} else {
			draftRotation = (draftRotation + 1) & 3;
			audio.play("move");
			refreshTarget();
		}
	}

	private void resizeTarget(float factor) {
		if (target == null || !target.isBrick() || !session.canBuild()) {
			return;
		}
		Brick resized = BuildTools.resized(target.brick(), factor);
		if (resized == null || !BuildTools.valid(session.world(), resized)) {
			showToast("Brick is at its size limit.", 1.2f);
			audio.play("error");
			return;
		}
		if (session.updateBrick(resized)) {
			audio.play("move");
		}
	}

	private void pickTarget() {
		if (target == null || !target.isBrick()) {
			return;
		}
		Brick b = target.brick();
		currentColor = b.color() & 0xFFFFFF;
		colorLabel = String.format(Locale.ROOT, "Picked #%06X", currentColor);
		Material[] mats = Material.values();
		for (int i = 0; i < mats.length; i++) {
			if (mats[i] == b.material()) {
				materialIndex = i;
				break;
			}
		}
		audio.playClick();
		showToast("Picked " + b.material().displayName() + " " + colorLabel, 1.4f);
		refreshTarget();
	}

	// ------------------------------------------------------------------
	// Per-frame update
	// ------------------------------------------------------------------

	private void update(float dt) {
		Input in = window.input();
		GameSession.Status st = session.status();
		boolean waitingWorld = session.kind() == GameSession.Kind.MULTIPLAYER && session.world() == null;
		boolean connected = st.connected();

		if (options.smoke) {
			smokeScript();
		}

		// Apply look input before moving so movement follows the new facing.
		if (connected && !paused && !waitingWorld && !chatOpen && !showHelp) {
			float dx = options.smoke ? scriptedLookDx : pendingLookDx;
			float dy = options.smoke ? scriptedLookDy : pendingLookDy;
			if (dx != 0f || dy != 0f) {
				PlayerBody b = session.body();
				float inv = settings.invertY() ? -1f : 1f;
				session.look(b.yaw + dx, b.pitch - dy * inv);
			}
		}
		pendingLookDx = 0f;
		pendingLookDy = 0f;
		scriptedLookDx = 0f;
		scriptedLookDy = 0f;

		boolean blocked = paused || chatOpen || showHelp || waitingWorld || !connected;
		PlayerBody b = session.body();
		if (!blocked) {
			float fwd;
			float strafe;
			boolean jump;
			if (options.smoke) {
				fwd = scriptedForward;
				strafe = scriptedStrafe;
				jump = scriptedJump;
			} else {
				fwd = (in.isKeyDown(GLFW_KEY_W) ? 1f : 0f) - (in.isKeyDown(GLFW_KEY_S) ? 1f : 0f);
				strafe = (in.isKeyDown(GLFW_KEY_D) ? 1f : 0f) - (in.isKeyDown(GLFW_KEY_A) ? 1f : 0f);
				jump = in.isKeyDown(GLFW_KEY_SPACE);
			}
			float[] mv = PlayerPhysics.movementInput(fwd > 0f, fwd < 0f, strafe < 0f, strafe > 0f, b.yaw);
			session.step(dt, mv[0], mv[1], jump);
			if (Math.abs(b.vx) + Math.abs(b.vz) > 1.5f || !b.onGround) {
				localWalkPhase += dt * 10f;
			} else {
				localWalkPhase = 0f;
			}
		} else {
			session.idle(dt);
			if (!(options.smoke && !connected)) {
				localWalkPhase = 0f;
			}
		}
		scriptedForward = 0f;
		scriptedStrafe = 0f;
		scriptedJump = false;

		updateCamera();
		WorldData world = session.world();
		if (buildMode && world != null && connected) {
			refreshTarget();
		} else {
			target = null;
			preview = null;
		}

		// Held mouse button places repeatedly; the wheel cycles shape or resizes.
		placeCooldown = Math.max(0f, placeCooldown - dt);
		if (!options.smoke && buildMode && !blocked && world != null) {
			if (in.isMouseDown(GLFW_MOUSE_BUTTON_LEFT) && placeCooldown <= 0f) {
				placeAtTarget();
				placeCooldown = 0.17f;
			}
			float scroll = in.scrollY();
			if (scroll != 0f) {
				boolean shift = in.isKeyDown(GLFW_KEY_LEFT_SHIFT) || in.isKeyDown(GLFW_KEY_RIGHT_SHIFT);
				if (shift) {
					resizeTarget(scroll > 0f ? 1.25f : 0.8f);
				} else {
					cycleShape(scroll > 0f ? 1 : -1);
				}
			}
		}
		showPlayerList = !options.smoke ? !blocked && in.isKeyDown(GLFW_KEY_TAB) && st.kind() == GameSession.Kind.MULTIPLAYER
			: (options.demo && smokeFrame >= 42);

		for (String ev : session.drainEvents()) {
			switch (ev) {
				case "place" -> audio.play("place");
				case "delete" -> audio.play("delete");
				case "jump" -> audio.play("jump");
				case "land" -> audio.play("land");
				case "hurt" -> {
					audio.play("hurt");
					hurtFlash = 1f;
				}
				case "checkpoint" -> audio.play("checkpoint");
				case "chat" -> audio.play("chat");
				case "error" -> audio.play("hurt");
				case "saved" -> showToast("World saved.", 1.6f);
				default -> {
				}
			}
		}
		hurtFlash = Math.max(0f, hurtFlash - dt * 2.2f);
		if (toastTimer > 0f) {
			toastTimer = Math.max(0f, toastTimer - dt);
		}

		if (!options.smoke) {
			boolean wantCapture = connected && !paused && !waitingWorld && !leaveRequested;
			if (window.isMouseCaptured() != wantCapture) {
				window.setMouseCaptured(wantCapture);
			}
		}
		updateWindowTitle();
		if (options.smoke) {
			smokeFrame++;
		}
	}

	private void updateCamera() {
		PlayerBody b = session.body();
		camera.yaw = b.yaw;
		camera.pitch = b.pitch;
		camera.aspect = window.aspect();
		camera.fov = 70f;
		camera.near = 0.1f;
		camera.far = 700f;
		float eyeX = b.x;
		float eyeY = b.y + PlayerPhysics.EYE_HEIGHT;
		float eyeZ = b.z;
		if (settings.cameraMode() == 0) {
			camera.position.set(eyeX, eyeY, eyeZ);
		} else {
			Vector3f fwd = camera.forward();
			float dist = THIRD_PERSON_DISTANCE;
			WorldData w = session.world();
			if (w != null) {
				for (float t = 1.0f; t <= THIRD_PERSON_DISTANCE; t += 0.5f) {
					if (Raycast.pointBlocked(w, eyeX - fwd.x * t, eyeY - fwd.y * t, eyeZ - fwd.z * t)) {
						dist = Math.max(0.8f, t - 1.0f);
						break;
					}
				}
			}
			camera.position.set(eyeX - fwd.x * dist, eyeY - fwd.y * dist + 1.2f, eyeZ - fwd.z * dist);
			if (w != null) {
				float ground = Raycast.surfaceHeight(w, camera.position.x, camera.position.z);
				if (!Float.isNaN(ground) && camera.position.y < ground + 0.6f) {
					camera.position.y = ground + 0.6f;
				}
			}
		}
		camera.update();
	}

	private void showToast(String text, float seconds) {
		toast = text == null ? "" : text;
		toastTimer = seconds;
	}

	private void updateWindowTitle() {
		GameSession.Status st = session.status();
		String t;
		if (st.kind() == GameSession.Kind.MULTIPLAYER) {
			t = "earthflax - " + st.serverName() + (st.connected() ? "" : " (disconnected)");
		} else {
			WorldData w = session.world();
			t = "earthflax - " + (w != null ? w.name() : "loading") + " [local]";
		}
		if (!t.equals(lastTitle)) {
			lastTitle = t;
			window.setTitle(t);
		}
	}

	private void saveScreenshotNow() {
		try {
			String name = "screenshot-" + DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").format(LocalDateTime.now()) + ".png";
			Path file = paths.screenshotsDir().resolve(name);
			Files.createDirectories(file.getParent());
			Screenshot.saveBackBuffer(window.width(), window.height(), file);
			showToast("Screenshot saved: " + name, 2.5f);
		} catch (IOException | RuntimeException e) {
			showToast("Screenshot failed: " + e.getMessage(), 2.5f);
		}
	}

	// ------------------------------------------------------------------
	// Scripted demo used by --smoke --demo (automated end-to-end checks)
	// ------------------------------------------------------------------

	private void smokeScript() {
		if (!options.demo) {
			return;
		}
		int f = smokeFrame;
		// Walk forward and jump early on so characters and animation are exercised.
		if (f >= 2 && f <= 11) {
			scriptedForward = 1f;
		}
		if (f == 5) {
			scriptedJump = true;
		}
		if (f == 12) {
			toggleBuildMode();
		}
		if (f == 13) {
			scriptedLookDy = 5f; // look slightly down toward the ground
		}
		if (f == 24) {
			scriptedLookDy = 7f;
		}
		if (f == 16) {
			placeAtTarget();
		}
		if (f == 20) {
			setPalette(colorIndex + 3);
			setMaterial(1);
			scriptedLookDx = 9f;
		}
		if (f == 24) {
			placeAtTarget();
		}
		if (f == 28) {
			cycleShape(1);
			scriptedLookDx = -16f;
			scriptedLookDy = -3f;
		}
		if (f == 32) {
			placeAtTarget();
		}
		if (f == 34) {
			scriptedLookDx = 8f;
			setPalette(colorIndex + 4);
		}
		if (f == 36) {
			placeAtTarget();
		}
		if (f == 38) {
			session.sendChat("Hello from the earthflax smoke demo!");
		}
		if (f == 40) {
			showToast("Demo: build mode active - bricks placed, chat sent.", 4f);
		}
		if (options.smokeFrames > 48 && f == 46) {
			// Exercise rotate/resize/pick on the most recent target.
			rotateTarget();
			resizeTarget(1.25f);
		}
	}

	// ------------------------------------------------------------------
	// Rendering
	// ------------------------------------------------------------------

	private void renderFrame() {
		int fbw = window.width();
		int fbh = window.height();
		GL11.glViewport(0, 0, fbw, fbh);
		GL11.glClearColor(0.03f, 0.05f, 0.10f, 1f);
		GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
		GameSession.Status st = session.status();
		WorldData world = session.world();
		boolean loaded = world != null && st.connected();
		if (loaded) {
			if (worldRenderer == null || renderedWorld != world) {
				if (worldRenderer != null) {
					worldRenderer.close();
				}
				worldRenderer = new WorldRenderer(world);
				renderedWorld = world;
			}
			boolean shadows = settings.shadows() && settings.renderQuality() > 0;
			RenderContext ctx = worldRenderer.context(camera, session.worldTime(), shadows);
			sky.render(camera, ctx.lighting());
			worldRenderer.render(ctx);

			characters.begin(ctx);
			for (RemotePlayer rp : session.remotePlayers()) {
				if (rp.visible()) {
					characters.render(rp.position(), rp.yaw(), rp.pitch(), rp.avatar(), rp.flags(), rp.walkPhase());
				}
			}
			PlayerBody b = session.body();
			if (settings.cameraMode() != 0) {
				int flags = (b.onGround ? PlayerState.FLAG_ON_GROUND : 0)
					| (Math.abs(b.vx) + Math.abs(b.vz) > 1.5f ? PlayerState.FLAG_MOVING : 0);
				characters.render(tmp.set(b.x, b.y, b.z), b.yaw, b.pitch, session.localAvatar(), flags, localWalkPhase);
			}
			characters.end();

			outlines.begin(camera);
			if (buildMode) {
				if (target != null) {
					if (target.isBrick()) {
						Brick tb = target.brick();
						outlines.drawBox(tb.x(), tb.y(), tb.z(), tb.extentX() + 0.18f, tb.sy() + 0.18f, tb.extentZ() + 0.18f, 0xFFFFD866);
					} else {
						outlines.drawBox(target.x(), target.y() + 0.12f, target.z(), 1.2f, 0.1f, 1.2f, 0xFF66E0FF);
					}
				}
				if (preview != null) {
					outlines.drawBox(preview.x(), preview.y(), preview.z(), preview.extentX() + 0.06f, preview.sy() + 0.06f, preview.extentZ() + 0.06f, 0xCC7CF0FF);
				}
				SpawnPoint sp = world.spawn();
				outlines.drawBox(sp.x(), sp.y() + 1.5f, sp.z(), 2.2f, 3f, 2.2f, 0xCC7CFF8A);
				for (Checkpoint cp : world.checkpoints()) {
					outlines.drawBox(cp.x(), cp.y() + 1.5f, cp.z(), 2.2f, 3f, 2.2f, 0xCCFFD866);
				}
			}
			outlines.end();
		}
		ui.begin(fbw, fbh);
		if (loaded) {
			drawNameTags(ui, fbw, fbh);
		}
		hud.render(ui, buildModel(fbw, fbh));
		ui.end();
	}

	private void drawNameTags(UiRenderer ui, int fbw, int fbh) {
		for (RemotePlayer rp : session.remotePlayers()) {
			if (!rp.visible()) {
				continue;
			}
			Vector3f head = new Vector3f(rp.position()).add(0f, 5.7f, 0f);
			if (camera.position.distance(head) > 120f) {
				continue;
			}
			if (!camera.worldToScreen(head, fbw, fbh, tmp)) {
				continue;
			}
			if (tmp.x < -120f || tmp.x > fbw + 120f || tmp.y < -40f || tmp.y > fbh + 40f) {
				continue;
			}
			String name = rp.username();
			float scale = 0.62f;
			float tw = ui.textWidth(name, scale);
			float x = tmp.x - tw * 0.5f;
			float y = tmp.y - ui.lineHeight(scale);
			ui.rect(x - 7f, y, tw + 14f, ui.lineHeight(scale) + 2f, 0x99101418);
			ui.text(x, y + 1f, name, HudRenderer.roleColor(rp.role()), scale);
		}
	}

	private HudRenderer.Model buildModel(int fbw, int fbh) {
		HudRenderer.Model m = new HudRenderer.Model();
		m.width = fbw;
		m.height = fbh;
		m.status = session.status();
		WorldData w = session.world();
		m.worldName = w != null ? w.name() : m.status.worldName();
		m.timeOfDay = session.worldTime();
		m.chat = session.chat();
		m.players = session.players();
		m.localId = session.localPlayerId();
		m.waitingForWorld = session.kind() == GameSession.Kind.MULTIPLAYER && w == null && m.status.connected();
		m.chatOpen = chatOpen;
		m.chatBuffer = chatBuffer.toString();
		m.buildMode = buildMode;
		m.canBuild = session.canBuild();
		m.shapeIndex = shapeIndex;
		m.colorIndex = colorIndex;
		m.currentColor = currentColor;
		m.colorLabel = colorLabel;
		m.material = Material.values()[Math.floorMod(materialIndex, Material.values().length)];
		m.draftRotation = draftRotation;
		m.target = target;
		m.preview = preview;
		m.brickCount = w != null ? w.brickCount() : 0;
		m.paused = paused;
		m.showHelp = showHelp;
		m.showPlayerList = showPlayerList;
		m.toast = toast;
		m.toastAlpha = toastTimer <= 0f ? 0f : Math.max(0f, Math.min(1f, toastTimer / 0.35f));
		m.hurtFlash = hurtFlash;
		m.crosshair = !options.smoke && w != null && m.status.connected();
		Input in = window.input();
		m.mouseX = in.mouseX();
		m.mouseY = in.mouseY();
		m.localFirstPerson = settings.cameraMode() == 0;
		m.nowMs = System.currentTimeMillis();
		return m;
	}

	@Override
	public void close() {
		if (closed) {
			return;
		}
		closed = true;
		try {
			if (worldRenderer != null) {
				worldRenderer.close();
			}
		} catch (RuntimeException ignored) {
		}
		try {
			characters.close();
			sky.close();
			outlines.close();
			ui.close();
		} catch (RuntimeException ignored) {
		}
		audio.close();
		window.close();
		if (session != null) {
			session.close();
		}
	}
}
