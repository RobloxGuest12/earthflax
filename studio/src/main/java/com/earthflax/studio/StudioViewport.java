package com.earthflax.studio;

import com.earthflax.common.world.Brick;
import com.earthflax.common.world.Checkpoint;
import com.earthflax.common.world.SpawnPoint;
import com.earthflax.common.world.WorldData;
import com.earthflax.engine.Camera;
import com.earthflax.engine.Gl;
import com.earthflax.engine.Input;
import com.earthflax.engine.OutlineRenderer;
import com.earthflax.engine.RenderContext;
import com.earthflax.engine.SkyRenderer;
import com.earthflax.engine.UiRenderer;
import com.earthflax.engine.Window;
import com.earthflax.engine.WorldRenderer;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;

import static org.lwjgl.glfw.GLFW.*;

/**
205      * Interactive 3D OpenGL viewport for earthflax Studio: orbits around the
206      * world spawn, renders bricks/terrain/sky via the engine, handles mouse-pick
207      * ray casting via {@link StudioRaycast}, and allows placing, selecting,
208      * moving, rotating, resizing, and deleting bricks, terrain edits, spawn and
209      * checkpoints in real time.
210      */
public final class StudioViewport implements AutoCloseable {

	private static final float REACH = 150f;
	private static final float MIN_DIST = 4f;
	private static final float MAX_DIST = 160f;

	private final StudioModel model;
	private final Window window;
	private final SkyRenderer sky;
	private final OutlineRenderer outlines;
	private final UiRenderer ui;
	private final Camera camera = new Camera();

	private WorldRenderer worldRenderer;
	private WorldData renderedWorld;

	// Orbit camera state
	private final Vector3f focus = new Vector3f();
	private float orbitYaw = 35f;
	private float orbitPitch = -28f;
	private float orbitDist = 24f;

	// Mouse drag tracking for orbit
	private boolean rightDragging;
	private double lastMouseX;
	private double lastMouseY;

	// Placement/selection raycast result
	private StudioRaycast.Hit targetHit;
	private Brick previewBrick;
	private boolean closed;

	public StudioViewport(StudioModel model) {
		this.model = model;
		this.window = Window.create("earthflax studio - " + model.slug(), 1280, 720, true);
		this.sky = new SkyRenderer();
		this.outlines = new OutlineRenderer();
		this.ui = new UiRenderer();

		SpawnPoint sp = model.world().spawn();
		focus.set(sp.x(), sp.y() + 1.5f, sp.z());
		Gl.error("studio viewport init");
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
		} catch (Throwable ignored) {
		}
		try {
			sky.close();
		} catch (Throwable ignored) {
		}
		try {
			outlines.close();
		} catch (Throwable ignored) {
		}
		try {
			ui.close();
		} catch (Throwable ignored) {
		}
		try {
			window.close();
		} catch (Throwable ignored) {
		}
	}

	/** Runs the viewport loop until the window closes or quit is requested. Returns exit code. */
	public int run() {
		long last = System.nanoTime();
		while (!window.shouldClose()) {
			window.pollEvents();
			long now = System.nanoTime();
			float dt = Math.min(0.1f, (now - last) / 1e9f);
			last = now;

			handleInput();
			updateCamera();
			refreshHit();

			renderFrame();
			window.swapBuffers();
		}
		return 0;
	}

	private void handleInput() {
		Input in = window.input();
		boolean ctrl = in.isKeyDown(GLFW_KEY_LEFT_CONTROL) || in.isKeyDown(GLFW_KEY_RIGHT_CONTROL);
		boolean shift = in.isKeyDown(GLFW_KEY_LEFT_SHIFT) || in.isKeyDown(GLFW_KEY_RIGHT_SHIFT);
		// Esc always exits; Q exits unless Shift is held (Shift+Q pans the focus down).
		if (in.wasKeyPressed(GLFW_KEY_ESCAPE) || (in.wasKeyPressed(GLFW_KEY_Q) && !shift)) {
			window.requestClose();
			return;
		}

		if (ctrl && in.wasKeyPressed(GLFW_KEY_Z)) {
			model.undo();
			return;
		}
		if (ctrl && in.wasKeyPressed(GLFW_KEY_S)) {
			try {
				model.save();
			} catch (Exception e) {
				System.err.println("Could not save: " + e.getMessage());
			}
			return;
		}

		// Orbit camera with right mouse button or middle mouse button drag
		boolean rm = in.isMouseDown(GLFW_MOUSE_BUTTON_RIGHT) || in.isMouseDown(GLFW_MOUSE_BUTTON_MIDDLE);
		if (rm) {
			if (!rightDragging) {
				rightDragging = true;
				lastMouseX = in.mouseX();
				lastMouseY = in.mouseY();
			} else {
				double dx = in.mouseX() - lastMouseX;
				double dy = in.mouseY() - lastMouseY;
				lastMouseX = in.mouseX();
				lastMouseY = in.mouseY();
				orbitYaw -= (float) (dx * 0.35f);
				orbitPitch = Math.max(-85f, Math.min(85f, orbitPitch - (float) (dy * 0.35f)));
			}
		} else {
			rightDragging = false;
		}

		// Scroll: zoom (when not holding T) or terrain edit (when holding T)
		float scroll = in.scrollY();
		if (scroll != 0f) {
			if (in.isKeyDown(GLFW_KEY_T)) {
				// Terrain height edits with scroll wheel when holding T
				if (targetHit != null) {
					if (targetHit.isGround()) {
						model.editTerrainAt(targetHit.x(), targetHit.z(), scroll > 0f ? model.terrainStep() : -model.terrainStep());
					}
				}
			} else {
				orbitDist = Math.max(MIN_DIST, Math.min(MAX_DIST, orbitDist - scroll * 2.5f));
			}
		}

		// Arrow keys or WASD focus panning when Shift is held
		float panSpeed = 12f * (1f / 60f);
		Vector3f fwd = camera.forward();
		Vector3f right = camera.right();
		// flatten forward on XZ plane for panning
		Vector3f flatFwd = new Vector3f(fwd.x, 0f, fwd.z).normalize();
		if (shift) {
			if (in.isKeyDown(GLFW_KEY_W) || in.isKeyDown(GLFW_KEY_UP)) {
				focus.fma(panSpeed, flatFwd);
			}
			if (in.isKeyDown(GLFW_KEY_S) || in.isKeyDown(GLFW_KEY_DOWN)) {
				focus.fma(-panSpeed, flatFwd);
			}
			if (in.isKeyDown(GLFW_KEY_D) || in.isKeyDown(GLFW_KEY_RIGHT)) {
				focus.fma(panSpeed, right);
			}
			if (in.isKeyDown(GLFW_KEY_A) || in.isKeyDown(GLFW_KEY_LEFT)) {
				focus.fma(-panSpeed, right);
			}
			if (in.isKeyDown(GLFW_KEY_E)) {
				focus.y += panSpeed;
			}
			if (in.isKeyDown(GLFW_KEY_Q)) {
				focus.y -= panSpeed;
			}
		} else {
			// Tool shortcuts when not panning
			if (in.wasKeyPressed(GLFW_KEY_SPACE)) {
				// Center focus on current selection or spawn
				if (model.selection() == StudioModel.Selection.BRICK && model.selectedBrick() != null) {
					Brick b = model.selectedBrick();
					focus.set(b.x(), b.y(), b.z());
				} else if (model.selection() == StudioModel.Selection.SPAWN) {
					SpawnPoint sp = model.world().spawn();
					focus.set(sp.x(), sp.y() + 1.5f, sp.z());
				}
			}
			if (in.wasKeyPressed(GLFW_KEY_DELETE) || in.wasKeyPressed(GLFW_KEY_BACKSPACE)) {
				if (model.selection() == StudioModel.Selection.BRICK) {
					model.deleteSelectedBrick();
				} else if (model.selection() == StudioModel.Selection.CHECKPOINT) {
					model.removeSelectedCheckpoint();
				}
			}
			if (in.wasKeyPressed(GLFW_KEY_R)) {
				if (model.selection() == StudioModel.Selection.BRICK) {
					model.rotateBrick(model.selectedBrickId(), 1);
				} else if (model.selection() == StudioModel.Selection.SPAWN) {
					model.rotateSpawn(90f);
				}
			}
			if (in.wasKeyPressed(GLFW_KEY_D) && ctrl) {
				if (model.selection() == StudioModel.Selection.BRICK) {
					model.duplicateBrick(model.selectedBrickId());
				}
			}
			if (in.wasKeyPressed(GLFW_KEY_G)) {
				model.cycleGridSnap();
			}
			if (in.wasKeyPressed(GLFW_KEY_C)) {
				model.cycleColor(1);
			}
			if (in.wasKeyPressed(GLFW_KEY_M)) {
				model.cycleMaterial(1);
			}
			if (in.wasKeyPressed(GLFW_KEY_TAB)) {
				model.cycleShape(1);
			}
		}

		// Left click: place or select
		if (in.wasMousePressed(GLFW_MOUSE_BUTTON_LEFT)) {
			// Ignore if clicking on UI area (top header panel)
			if (in.mouseY() > 70f) {
				if (targetHit != null) {
					if (targetHit.isBrick() && !shift) {
						model.selectBrick(targetHit.brick().id());
					} else if (targetHit.isGround() || (targetHit.isBrick() && shift)) {
						if (previewBrick != null) {
							model.placeBrick(previewBrick);
						}
					}
				} else {
					model.selectNone();
				}
			}
		}

		// Terrain height edits with scroll wheel when holding T
		if (in.isKeyDown(GLFW_KEY_T) && scroll != 0f) {
			if (targetHit != null) {
				model.editTerrainAt(targetHit.x(), targetHit.z(), scroll > 0f ? model.terrainStep() : -model.terrainStep());
			}
		}
}

private void updateCamera() {
		camera.yaw = orbitYaw;
		camera.pitch = orbitPitch;
		camera.aspect = window.aspect();
		camera.fov = 70f;
		camera.near = 0.1f;
		camera.far = 700f;

		// Compute camera position from focus and spherical angles
		float radYaw = (float) Math.toRadians(orbitYaw);
		float radPitch = (float) Math.toRadians(orbitPitch);
		float cp = (float) Math.cos(radPitch);
		float sp = (float) Math.sin(radPitch);
		float sy = (float) Math.sin(radYaw);
		float cy = (float) Math.cos(radYaw);

		// forward vector points into screen
		float fx = sy * cp;
		float fy = sp;
		float fz = -cy * cp;

		camera.position.set(
			focus.x - fx * orbitDist,
			focus.y - fy * orbitDist,
			focus.z - fz * orbitDist
		);
		camera.update();
	}

	private void refreshHit() {
		Input in = window.input();
		Vector3f dir = StudioRaycast.rayDirection(camera, (float) in.mouseX(), (float) in.mouseY(), window.width(), window.height());
		targetHit = StudioRaycast.cast(model.world(), camera.position.x, camera.position.y, camera.position.z, dir.x, dir.y, dir.z, REACH);
		previewBrick = model.previewDraft(targetHit);
	}

	private void renderFrame() {
		int fbw = window.width();
		int fbh = window.height();
		GL11.glViewport(0, 0, fbw, fbh);
		GL11.glClearColor(0.04f, 0.06f, 0.12f, 1f);
		GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);

		WorldData world = model.world();
		if (worldRenderer == null || renderedWorld != world) {
			if (worldRenderer != null) {
				worldRenderer.close();
			}
			worldRenderer = new WorldRenderer(world);
			renderedWorld = world;
		}

		RenderContext ctx = worldRenderer.context(camera, world.timeOfDay(), false);
		sky.render(camera, ctx.lighting());
		worldRenderer.render(ctx);

		// Outline pass for selection, target, preview, spawn, checkpoints
		outlines.begin(camera);
		if (model.selection() == StudioModel.Selection.BRICK) {
			Brick sel = model.selectedBrick();
			if (sel != null) {
				outlines.drawBox(sel.x(), sel.y(), sel.z(), sel.extentX() + 0.18f, sel.sy() + 0.18f, sel.extentZ() + 0.18f, 0xFFFFD866);
			}
		}
		if (targetHit != null) {
			if (targetHit.isBrick()) {
				Brick tb = targetHit.brick();
				outlines.drawBox(tb.x(), tb.y(), tb.z(), tb.extentX() + 0.12f, tb.sy() + 0.12f, tb.extentZ() + 0.12f, 0xFF66E0FF);
			} else if (targetHit.isGround()) {
				outlines.drawBox(targetHit.x(), targetHit.y() + 0.05f, targetHit.z(), 1.2f, 0.1f, 1.2f, 0xFF66E0FF);
			}
		}
		if (previewBrick != null) {
			outlines.drawBox(previewBrick.x(), previewBrick.y(), previewBrick.z(),
				previewBrick.extentX() + 0.06f, previewBrick.sy() + 0.06f, previewBrick.extentZ() + 0.06f, 0xCC7CF0FF);
		}
		SpawnPoint sp = world.spawn();
		outlines.drawBox(sp.x(), sp.y() + 1.5f, sp.z(), 2.2f, 3f, 2.2f, 0xCC7CFF8A);
		for (int i = 0; i < world.checkpoints().size(); i++) {
			Checkpoint cp = world.checkpoints().get(i);
			int col = (model.selection() == StudioModel.Selection.CHECKPOINT && model.selectedCheckpoint() == i)
				? 0xFFFFD866 : 0xCCFFD866;
			outlines.drawBox(cp.x(), cp.y() + 1.5f, cp.z(), 2.2f, 3f, 2.2f, col);
		}
		outlines.end();

		// HUD UI pass
		ui.begin(fbw, fbh);
		drawHud(ui, fbw, fbh);
		ui.end();
	}

	private void drawHud(UiRenderer ui, int fbw, int fbh) {
		// Top toolbar panel
		ui.panel(16f, 16f, Math.min(640f, fbw - 32f), 52f, 0xD8141826, 0xFF5A7BD6);
		String title = model.project().name() + (model.dirty() ? " *" : "");
		ui.textShadow(28f, 26f, title, 0xFFFFFFFF, 0.9f);
		String stats = "Bricks: " + model.world().brickCount() + "  Mode: " + model.project().gameMode();
		ui.textShadow(28f, 48f, stats, 0xFF9FF28C, 0.7f);

		// Current draft settings status badge
		String draftInfo = "Shape: " + model.shape().name() + " | Mat: " + model.material().displayName()
			+ " | Color: " + model.colorLabel() + " | Snap: " + model.gridSnap();
		ui.textRight(fbw - 28f, 28f, draftInfo, 0xFFE0E8FF, 0.75f);
		if (!model.lastAction().isEmpty()) {
			ui.textRight(fbw - 28f, 48f, model.lastAction(), 0xFFFFD866, 0.75f);
		}

		// Bottom help hint bar
		ui.panel(16f, fbh - 44f, Math.min(840f, fbw - 32f), 32f, 0xC0141826, 0xFF3E4E7A);
		ui.text(28f, fbh - 35f, "Right-Drag: Orbit  |  Scroll: Zoom  |  Shift+WASD: Pan  |  Left-Click: Place/Select  |  R: Rotate  |  Ctrl+Z: Undo  |  Ctrl+S: Save  |  Esc: Exit", 0xFFD0D8F0, 0.65f);
	}
}
