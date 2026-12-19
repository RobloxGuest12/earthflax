package com.earthflax.studio;

import com.earthflax.common.gameplay.GameMode;
import com.earthflax.common.paths.EarthflaxPaths;
import com.earthflax.common.project.ProjectFile;
import com.earthflax.common.world.Brick;
import com.earthflax.common.world.Checkpoint;
import com.earthflax.common.world.Material;
import com.earthflax.common.world.SpawnPoint;
import com.earthflax.common.world.WorldData;
import com.earthflax.common.world.WorldTemplates;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * Editable state of one Studio project: the {@link ProjectFile}, selection,
 * draft settings, undo history and every brick / terrain / spawn / checkpoint
 * operation. No OpenGL here, so the whole editor model is unit-testable.
 */
public final class StudioModel {

	public enum Selection {
		NONE, BRICK, SPAWN, CHECKPOINT, TERRAIN
	}

	private static final int UNDO_LIMIT = 40;
	private static final float GRID_MIN = 0.5f;

	private record Snapshot(WorldData world, String projectName, String description, String gameMode,
		Selection selection, int brickId, int checkpoint) {
	}

	private final EarthflaxPaths paths;
	private final Path file;
	private final ProjectFile project;
	private final Deque<Snapshot> undo = new ArrayDeque<>();

	private boolean dirty;
	private Selection selection = Selection.NONE;
	private int selectedBrickId = -1;
	private int selectedCheckpoint = -1;

	// Draft settings for the Place / Terrain tools.
	private int shapeIndex = 1;
	private int materialIndex = 0;
	private int colorIndex = 0;
	private int currentColor = StudioAssets.paletteColor(0);
	private int draftRotation;
	private int brushRadius = 4;
	private int terrainStep = 2;
	private float gridSnap = 1f;
	private String lastAction = "";

	private StudioModel(EarthflaxPaths paths, Path file, ProjectFile project, boolean dirty) {
		this.paths = paths;
		this.file = file;
		this.project = project;
		this.dirty = dirty;
	}

	static StudioModel wrap(EarthflaxPaths paths, Path file, ProjectFile project, boolean dirty) {
		return new StudioModel(paths, file, project, dirty);
	}

	// ------------------------------------------------------------------
	// Accessors
	// ------------------------------------------------------------------

	public EarthflaxPaths paths() {
		return paths;
	}

	public Path file() {
		return file;
	}

	public String slug() {
		String n = file == null ? "project" : file.getFileName().toString();
		return n.toLowerCase(Locale.ROOT).endsWith(ProjectFile.EXTENSION)
			? n.substring(0, n.length() - ProjectFile.EXTENSION.length()) : n;
	}

	public ProjectFile project() {
		return project;
	}

	public WorldData world() {
		return project.world();
	}

	public boolean dirty() {
		return dirty;
	}

	public void markSaved() {
		dirty = false;
	}

	private void markDirty() {
		dirty = true;
	}

	public String lastAction() {
		return lastAction;
	}

	public Selection selection() {
		return selection;
	}

	public int selectedBrickId() {
		return selectedBrickId;
	}

	public int selectedCheckpoint() {
		return selectedCheckpoint;
	}

	public Brick selectedBrick() {
		if (selection != Selection.BRICK) {
			return null;
		}
		Brick b = world().brick(selectedBrickId);
		return b;
	}

	public Checkpoint selectedCheckpointValue() {
		if (selection != Selection.CHECKPOINT) {
			return null;
		}
		List<Checkpoint> list = world().checkpoints();
		return selectedCheckpoint >= 0 && selectedCheckpoint < list.size() ? list.get(selectedCheckpoint) : null;
	}

	public boolean canUndo() {
		return !undo.isEmpty();
	}

	// ------------------------------------------------------------------
	// Selection
	// ------------------------------------------------------------------

	public void selectNone() {
		selection = Selection.NONE;
		selectedBrickId = -1;
		selectedCheckpoint = -1;
	}

	public void selectBrick(int id) {
		if (world().brick(id) != null) {
			selection = Selection.BRICK;
			selectedBrickId = id;
			selectedCheckpoint = -1;
		}
	}

	public void selectSpawn() {
		selection = Selection.SPAWN;
		selectedBrickId = -1;
		selectedCheckpoint = -1;
	}

	public void selectCheckpoint(int index) {
		if (index >= 0 && index < world().checkpoints().size()) {
			selection = Selection.CHECKPOINT;
			selectedBrickId = -1;
			selectedCheckpoint = index;
		}
	}

	public void selectTerrain() {
		selection = Selection.TERRAIN;
		selectedBrickId = -1;
		selectedCheckpoint = -1;
	}

	// ------------------------------------------------------------------
	// Draft settings
	// ------------------------------------------------------------------

	public int shapeIndex() {
		return shapeIndex;
	}

	public StudioAssets.Shape shape() {
		return StudioAssets.SHAPES.get(Math.floorMod(shapeIndex, StudioAssets.SHAPES.size()));
	}

	public void setShapeIndex(int index) {
		shapeIndex = Math.floorMod(index, StudioAssets.SHAPES.size());
	}

	public void cycleShape(int delta) {
		setShapeIndex(shapeIndex + delta);
	}

	public int materialIndex() {
		return materialIndex;
	}

	public Material material() {
		Material[] mats = Material.values();
		return mats[Math.floorMod(materialIndex, mats.length)];
	}

	public void setMaterialIndex(int index) {
		materialIndex = Math.floorMod(index, Material.values().length);
	}

	public void cycleMaterial(int delta) {
		setMaterialIndex(materialIndex + delta);
	}

	public int colorIndex() {
		return colorIndex;
	}

	public int currentColor() {
		return currentColor;
	}

	public String colorLabel() {
		String name = null;
		for (int i = 0; i < StudioAssets.PALETTE.length; i++) {
			if (StudioAssets.PALETTE[i] == currentColor) {
				name = StudioAssets.PALETTE_NAMES[i];
				colorIndex = i;
				break;
			}
		}
		return (name != null ? name + " " : "") + StudioAssets.hex(currentColor);
	}

	public void setColorIndex(int index) {
		colorIndex = Math.floorMod(index, StudioAssets.PALETTE.length);
		currentColor = StudioAssets.paletteColor(colorIndex);
	}

	public void cycleColor(int delta) {
		setColorIndex(colorIndex + delta);
	}

	public void setColorRgb(int rgb) {
		currentColor = rgb & 0xFFFFFF;
		colorIndex = StudioAssets.nearestPaletteIndex(currentColor);
	}

	public int draftRotation() {
		return draftRotation;
	}

	public void rotateDraft(int delta) {
		draftRotation = Math.floorMod(draftRotation + delta, 4);
	}

	public int brushRadius() {
		return brushRadius;
	}

	public void setBrushRadius(int radius) {
		brushRadius = Math.max(2, Math.min(24, radius));
	}

	public int terrainStep() {
		return terrainStep;
	}

	public void setTerrainStep(int step) {
		terrainStep = Math.max(1, Math.min(8, step));
	}

	public float gridSnap() {
		return gridSnap;
	}

	public void setGridSnap(float snap) {
		gridSnap = snap >= 2f ? 2f : (snap >= 1f ? 1f : GRID_MIN);
	}

	public void cycleGridSnap() {
		gridSnap = gridSnap >= 2f ? 0.5f : (gridSnap >= 1f ? 2f : 1f);
	}

	/** The brick the Placing tool would create for the given ray hit, or null. */
	public Brick previewDraft(StudioRaycast.Hit hit) {
		return StudioAssets.draft(world(), hit, gridSnap, shape(), draftRotation, currentColor, material());
	}

	// ------------------------------------------------------------------
	// Undo
	// ------------------------------------------------------------------

	/** Pushes the current state onto the undo stack (call before a multi-step edit such as dragging). */
	public void beginAction() {
		pushUndo();
	}

	private void pushUndo() {
		undo.push(new Snapshot(world().copy(), project.name(), project.description(), project.gameMode(),
			selection, selectedBrickId, selectedCheckpoint));
		while (undo.size() > UNDO_LIMIT) {
			undo.removeLast();
		}
	}

	private void abortAction() {
		if (!undo.isEmpty()) {
			undo.pop();
		}
	}

	/** Restores the previous state. Returns false when there is nothing to undo. */
	public boolean undo() {
		if (undo.isEmpty()) {
			return false;
		}
		Snapshot s = undo.pop();
		project.world(s.world.copy());
		project.name(s.projectName);
		project.description(s.description);
		project.gameMode(s.gameMode);
		selection = s.selection;
		selectedBrickId = s.brickId;
		selectedCheckpoint = s.checkpoint;
		repairSelection();
		lastAction = "Undo";
		markDirty();
		return true;
	}

	private void repairSelection() {
		if (selection == Selection.BRICK && world().brick(selectedBrickId) == null) {
			selectNone();
		} else if (selection == Selection.CHECKPOINT && (selectedCheckpoint < 0 || selectedCheckpoint >= world().checkpoints().size())) {
			selectNone();
		}
	}

	// ------------------------------------------------------------------
	// Brick operations
	// ------------------------------------------------------------------

	public boolean placeBrick(Brick draft) {
		if (draft == null || !StudioAssets.valid(world(), draft)) {
			return false;
		}
		pushUndo();
		try {
			Brick added = world().addBrick(draft.withId(0));
			selectBrick(added.id());
			lastAction = "Placed brick #" + added.id();
			markDirty();
			return true;
		} catch (IllegalArgumentException e) {
			abortAction();
			return false;
		}
	}

	public boolean deleteBrick(int id) {
		if (world().brick(id) == null) {
			return false;
		}
		pushUndo();
		Brick removed = world().removeBrick(id);
		if (removed == null) {
			abortAction();
			return false;
		}
		if (selection == Selection.BRICK && selectedBrickId == id) {
			selectedBrickId = -1;
			selection = Selection.NONE;
		}
		lastAction = "Deleted brick #" + id;
		markDirty();
		return true;
	}

	public boolean deleteSelectedBrick() {
		Brick b = selectedBrick();
		return b != null && deleteBrick(b.id());
	}

	public boolean rotateBrick(int id, int delta) {
		Brick b = world().brick(id);
		if (b == null) {
			return false;
		}
		int rot = Math.floorMod(b.rotation() + delta, 4);
		if (rot == b.rotation()) {
			return false;
		}
		Brick next = b.withRotation(rot);
		if (!StudioAssets.valid(world(), next)) {
			return false;
		}
		pushUndo();
		try {
			world().updateBrick(next);
		} catch (IllegalArgumentException e) {
			abortAction();
			return false;
		}
		lastAction = "Rotated brick #" + id + " to " + (rot * 90) + " deg";
		markDirty();
		return true;
	}

	/** Moves a brick to an absolute position, recording one undo step. */
	public boolean moveBrick(int id, float x, float y, float z) {
		Brick b = world().brick(id);
		if (b == null || !StudioAssets.valid(world(), b.withPosition(x, y, z))) {
			return false;
		}
		if (b.x() == x && b.y() == y && b.z() == z) {
			return false;
		}
		pushUndo();
		return moveBrickLive(id, x, y, z);
	}

	/** Moves a brick without pushing undo (used during mouse drags after {@link #beginAction()}). */
	public boolean moveBrickLive(int id, float x, float y, float z) {
		Brick b = world().brick(id);
		if (b == null) {
			return false;
		}
		Brick next = b.withPosition(x, y, z);
		if (!StudioAssets.valid(world(), next)) {
			return false;
		}
		if (next.x() == b.x() && next.y() == b.y() && next.z() == b.z()) {
			return false;
		}
		try {
			world().updateBrick(next);
		} catch (IllegalArgumentException e) {
			return false;
		}
		lastAction = "Moved brick #" + id;
		markDirty();
		return true;
	}

	/** Nudges a brick relative to its current position (undoable single step). */
	public boolean nudgeBrick(int id, float dx, float dy, float dz) {
		Brick b = world().brick(id);
		if (b == null) {
			return false;
		}
		return moveBrick(id, b.x() + dx, b.y() + dy, b.z() + dz);
	}

	public boolean resizeBrick(int id, int axis, float factor) {
		Brick b = world().brick(id);
		if (b == null) {
			return false;
		}
		Brick next = StudioAssets.resized(b, axis, factor);
		if (next == null || !StudioAssets.valid(world(), next)) {
			return false;
		}
		pushUndo();
		try {
			world().updateBrick(next);
		} catch (IllegalArgumentException e) {
			abortAction();
			return false;
		}
		lastAction = "Resized brick #" + id;
		markDirty();
		return true;
	}

	public boolean setBrickColor(int id, int rgb) {
		Brick b = world().brick(id);
		if (b == null) {
			return false;
		}
		Brick next = b.withColor(rgb & 0xFFFFFF);
		if (next.color() == b.color()) {
			return false;
		}
		pushUndo();
		world().updateBrick(next);
		lastAction = "Recoloured brick #" + id;
		markDirty();
		return true;
	}

	public boolean cycleBrickMaterial(int id, int delta) {
		Brick b = world().brick(id);
		if (b == null) {
			return false;
		}
		Material[] mats = Material.values();
		int idx = 0;
		for (int i = 0; i < mats.length; i++) {
			if (mats[i] == b.material()) {
				idx = i;
				break;
			}
		}
		Material nextMat = mats[Math.floorMod(idx + delta, mats.length)];
		if (nextMat == b.material()) {
			return false;
		}
		pushUndo();
		world().updateBrick(b.withMaterial(nextMat));
		lastAction = "Brick #" + id + " is now " + nextMat.displayName();
		markDirty();
		return true;
	}

	public Brick duplicateBrick(int id) {
		Brick b = world().brick(id);
		if (b == null) {
			return null;
		}
		float ox = Math.max(1f, b.extentX() + 0.5f);
		float oz = Math.max(1f, b.extentZ() + 0.5f);
		float[][] offsets = {{ox, 0f}, {-ox, 0f}, {0f, oz}, {0f, -oz}, {ox, oz}, {-ox, -oz}};
		for (float[] off : offsets) {
			Brick copy = b.withId(0).withPosition(b.x() + off[0], b.y(), b.z() + off[1]);
			if (!StudioAssets.valid(world(), copy)) {
				continue;
			}
			pushUndo();
			try {
				Brick added = world().addBrick(copy);
				selectBrick(added.id());
				lastAction = "Duplicated brick #" + id + " as #" + added.id();
				markDirty();
				return added;
			} catch (IllegalArgumentException e) {
				abortAction();
				return null;
			}
		}
		return null;
	}

	// ------------------------------------------------------------------
	// Terrain
	// ------------------------------------------------------------------

	/** Raises (+) or lowers (-) the terrain around a world position with the current brush radius. */
	public boolean editTerrainAt(float worldX, float worldZ, int delta) {
		int before = world().revision();
		pushUndo();
		world().editTerrain(worldX, worldZ, delta, brushRadius);
		if (world().revision() == before) {
			abortAction();
			return false;
		}
		selectTerrain();
		lastAction = (delta >= 0 ? "Raised" : "Lowered") + " terrain at " + StudioAssets.fmt(worldX) + ", " + StudioAssets.fmt(worldZ);
		markDirty();
		return true;
	}

	/** Resets every terrain column to height zero (the flat baseplate). */
	public boolean flattenTerrain() {
		if (!world().terrainEnabled()) {
			return false;
		}
		pushUndo();
		int cols = world().terrainColumns();
		for (int cz = 0; cz < cols; cz++) {
			for (int cx = 0; cx < cols; cx++) {
				world().setTerrainHeight(cx, cz, 0);
			}
		}
		lastAction = "Flattened terrain";
		markDirty();
		return true;
	}

	/** Number of terrain columns with a non-zero height. */
	public int raisedTerrainColumns() {
		if (!world().terrainEnabled()) {
			return 0;
		}
		int cols = world().terrainColumns();
		int count = 0;
		for (int cz = 0; cz < cols; cz++) {
			for (int cx = 0; cx < cols; cx++) {
				if (world().terrainHeight(cx, cz) > 0) {
					count++;
				}
			}
		}
		return count;
	}

	// ------------------------------------------------------------------
	// Spawn and checkpoints
	// ------------------------------------------------------------------

	public boolean setSpawn(float x, float y, float z, float yaw) {
		if (!world().validPosition(x, y, z)) {
			return false;
		}
		SpawnPoint old = world().spawn();
		SpawnPoint next = new SpawnPoint(x, y, z, SpawnPoint.normalizeYaw(yaw));
		if (sameSpawn(old, next)) {
			return false;
		}
		pushUndo();
		world().spawn(next);
		selection = Selection.SPAWN;
		selectedBrickId = -1;
		selectedCheckpoint = -1;
		lastAction = "Moved spawn point";
		markDirty();
		return true;
	}

	private static boolean sameSpawn(SpawnPoint a, SpawnPoint b) {
		return a.x() == b.x() && a.y() == b.y() && a.z() == b.z() && a.yaw() == b.yaw();
	}

	public boolean rotateSpawn(float delta) {
		SpawnPoint sp = world().spawn();
		return setSpawn(sp.x(), sp.y(), sp.z(), sp.yaw() + delta);
	}

	public boolean addCheckpoint(float x, float y, float z) {
		if (!world().validPosition(x, y, z) || world().checkpoints().size() >= WorldData.MAX_CHECKPOINTS) {
			return false;
		}
		String name = nextCheckpointName();
		pushUndo();
		try {
			world().addCheckpoint(new Checkpoint(name, x, y, z));
		} catch (IllegalArgumentException e) {
			abortAction();
			return false;
		}
		selectCheckpoint(world().checkpoints().size() - 1);
		lastAction = "Added " + name;
		markDirty();
		return true;
	}

	private String nextCheckpointName() {
		for (int n = 1; n < 10_000; n++) {
			String candidate = "Checkpoint " + n;
			boolean taken = false;
			for (Checkpoint cp : world().checkpoints()) {
				if (cp.name().equalsIgnoreCase(candidate)) {
					taken = true;
					break;
				}
			}
			if (!taken) {
				return candidate;
			}
		}
		return "Checkpoint";
	}

	public boolean removeCheckpoint(int index) {
		if (index < 0 || index >= world().checkpoints().size()) {
			return false;
		}
		pushUndo();
		Checkpoint removed = world().removeCheckpoint(index);
		if (removed == null) {
			abortAction();
			return false;
		}
		if (selection == Selection.CHECKPOINT) {
			if (selectedCheckpoint == index) {
				selectNone();
			} else if (selectedCheckpoint > index) {
				selectedCheckpoint--;
			}
		}
		lastAction = "Removed " + removed.name();
		markDirty();
		return true;
	}

	public boolean removeSelectedCheckpoint() {
		return selection == Selection.CHECKPOINT && removeCheckpoint(selectedCheckpoint);
	}

	/** Moves a checkpoint while keeping the list order intact. */
	public boolean moveCheckpoint(int index, float x, float y, float z) {
		List<Checkpoint> list = world().checkpoints();
		if (index < 0 || index >= list.size() || !world().validPosition(x, y, z)) {
			return false;
		}
		Checkpoint target = list.get(index);
		if (target.x() == x && target.y() == y && target.z() == z) {
			return false;
		}
		List<Checkpoint> tail = new ArrayList<>();
		for (int i = index + 1; i < list.size(); i++) {
			tail.add(list.get(i));
		}
		pushUndo();
		for (int i = list.size() - 1; i >= index; i--) {
			world().removeCheckpoint(i);
		}
		world().addCheckpoint(new Checkpoint(target.name(), x, y, z));
		for (Checkpoint cp : tail) {
			world().addCheckpoint(cp);
		}
		lastAction = "Moved " + target.name();
		markDirty();
		return true;
	}

	// ------------------------------------------------------------------
	// Project / world meta
	// ------------------------------------------------------------------

	public void setProjectName(String name) {
		String before = project.name();
		project.name(name);
		if (!project.name().equals(before)) {
			lastAction = "Renamed project";
			markDirty();
		}
	}

	public void setDescription(String description) {
		String before = project.description();
		project.description(description);
		if (!project.description().equals(before)) {
			markDirty();
		}
	}

	public void cycleGameMode(int delta) {
		GameMode[] modes = GameMode.values();
		GameMode current = GameMode.fromId(project.gameMode());
		int idx = 0;
		for (int i = 0; i < modes.length; i++) {
			if (modes[i] == current) {
				idx = i;
				break;
			}
		}
		GameMode next = modes[Math.floorMod(idx + delta, modes.length)];
		if (next == current) {
			return;
		}
		pushUndo();
		project.gameMode(next.id());
		lastAction = "Game mode: " + next.displayName();
		markDirty();
	}

	public boolean setBaseplateColor(int rgb) {
		if (world().baseplateColor() == (rgb & 0xFFFFFF)) {
			return false;
		}
		pushUndo();
		world().baseplateColor(rgb);
		lastAction = "Baseplate colour " + StudioAssets.hex(rgb);
		markDirty();
		return true;
	}

	public void setTimeOfDay(float hours) {
		float h = ((hours % 24f) + 24f) % 24f;
		if (Math.abs(world().timeOfDay() - h) < 0.02f) {
			return;
		}
		world().timeOfDay(h);
		markDirty();
	}

	/** Replaces the world with a built-in template (undoable). */
	public void applyTemplate(String template) {
		String id = template == null ? "" : template.trim().toLowerCase(Locale.ROOT);
		if (!WorldTemplates.ALL.contains(id)) {
			return;
		}
		pushUndo();
		WorldData fresh = WorldTemplates.create(id);
		String worldName = project.name();
		if (worldName == null || worldName.isBlank()) {
			worldName = id;
		}
		fresh.name(worldName);
		project.world(fresh);
		selectNone();
		lastAction = "Loaded template: " + id;
		markDirty();
	}

	public void save() throws IOException {
		project.touch();
		project.save(file);
		dirty = false;
	}
}
