package com.earthflax.common.world;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * The complete state of an earthflax world: a green studded baseplate, an
 * optional block-based terrain heightmap, player-placed bricks, the spawn
 * point and checkpoints.
 *
 * <p>Coordinates are in studs. The baseplate top surface is the plane y = 0
 * and spans [-size/2, +size/2] on the X and Z axes.
 */
public final class WorldData {

	public static final int MIN_SIZE = 16;
	public static final int MAX_SIZE = 1024;
	public static final int DEFAULT_SIZE = 128;
	public static final int DEFAULT_TERRAIN_CELL = 2;
	public static final int MAX_TERRAIN_HEIGHT = 64;
	public static final int MAX_BRICKS = 6000;
	public static final int MAX_CHECKPOINTS = 64;
	public static final float BASEPLATE_THICKNESS = 4f;
	public static final int DEFAULT_BASEPLATE_COLOR = 0x4E9A32;
	public static final float DEFAULT_TIME_OF_DAY = 14f;

	private String name = "Untitled World";
	private int size = DEFAULT_SIZE;
	private int baseplateColor = DEFAULT_BASEPLATE_COLOR;
	private float timeOfDay = DEFAULT_TIME_OF_DAY;
	private SpawnPoint spawn = new SpawnPoint(0f, 0f, 0f, 0f);
	private List<Checkpoint> checkpoints = new ArrayList<>();
	/** Flat array of (size / TERRAIN_CELL)^2 heights, or null for a flat world. */
	private int[] terrain;
	private List<Brick> bricks = new ArrayList<>();
	private int nextBrickId = 1;

	private transient Map<Integer, Brick> byId;
	private transient int revision;

	public WorldData() {
	}

	public WorldData(String name, int size) {
		this.name = sanitizeName(name);
		this.size = clampSize(size);
		this.nextBrickId = 1;
	}

	private static String sanitizeName(String value) {
		if (value == null || value.isBlank()) {
			return "Untitled World";
		}
		String trimmed = value.trim();
		return trimmed.length() > 64 ? trimmed.substring(0, 64) : trimmed;
	}

	private static int clampSize(int value) {
		int s = Math.max(MIN_SIZE, Math.min(MAX_SIZE, value));
		// Keep the world size a multiple of the terrain cell so columns tile exactly.
		return Math.max(MIN_SIZE, (s / DEFAULT_TERRAIN_CELL) * DEFAULT_TERRAIN_CELL);
	}

	// ------------------------------------------------------------------
	// Basic properties
	// ------------------------------------------------------------------

	public String name() {
		return name == null ? "Untitled World" : name;
	}

	public void name(String value) {
		this.name = sanitizeName(value);
		touch();
	}

	/** Width and depth of the baseplate in studs. */
	public int size() {
		return size;
	}

	public int baseplateColor() {
		return baseplateColor & 0xFFFFFF;
	}

	public void baseplateColor(int rgb) {
		this.baseplateColor = rgb & 0xFFFFFF;
		touch();
	}

	/** Time of day in hours, 0..24 (12 = noon). */
	public float timeOfDay() {
		return timeOfDay;
	}

	public void timeOfDay(float hours) {
		float h = hours % 24f;
		if (h < 0) {
			h += 24f;
		}
		this.timeOfDay = h;
		touch();
	}

	public SpawnPoint spawn() {
		return spawn == null ? new SpawnPoint(0f, 0f, 0f, 0f) : spawn;
	}

	public void spawn(SpawnPoint spawn) {
		if (spawn == null || !validPosition(spawn.x(), spawn.y(), spawn.z())) {
			throw new IllegalArgumentException("invalid spawn point");
		}
		this.spawn = new SpawnPoint(spawn.x(), spawn.y(), spawn.z(), spawn.yaw());
		touch();
	}

	/** World-space revision, incremented on every mutation (not persisted). */
	public int revision() {
		return revision;
	}

	/** Marks the world as changed and returns the new revision. */
	public int touch() {
		revision = revision == Integer.MAX_VALUE ? 1 : revision + 1;
		return revision;
	}

	// ------------------------------------------------------------------
	// Checkpoints
	// ------------------------------------------------------------------

	public List<Checkpoint> checkpoints() {
		if (checkpoints == null) {
			checkpoints = new ArrayList<>();
		}
		return Collections.unmodifiableList(checkpoints);
	}

	public void addCheckpoint(Checkpoint checkpoint) {
		if (checkpoints == null) {
			checkpoints = new ArrayList<>();
		}
		if (checkpoint == null || !validPosition(checkpoint.x(), checkpoint.y(), checkpoint.z())) {
			throw new IllegalArgumentException("invalid checkpoint position");
		}
		if (checkpoints.size() >= MAX_CHECKPOINTS) {
			throw new IllegalArgumentException("too many checkpoints (max " + MAX_CHECKPOINTS + ")");
		}
		checkpoints.add(new Checkpoint(checkpoint.name(), checkpoint.x(), checkpoint.y(), checkpoint.z()));
		touch();
	}

	public Checkpoint removeCheckpoint(int index) {
		if (checkpoints == null || index < 0 || index >= checkpoints.size()) {
			return null;
		}
		Checkpoint removed = checkpoints.remove(index);
		touch();
		return removed;
	}

	// ------------------------------------------------------------------
	// Terrain
	// ------------------------------------------------------------------

	public static int terrainCell() {
		return DEFAULT_TERRAIN_CELL;
	}

	public int terrainColumns() {
		return size / DEFAULT_TERRAIN_CELL;
	}

	public boolean terrainEnabled() {
		return terrain != null;
	}

	private int[] terrainArray() {
		if (terrain == null) {
			terrain = new int[terrainColumns() * terrainColumns()];
		}
		return terrain;
	}

	/** Height in studs (0..64) of a terrain column; 0 when there is no terrain. */
	public int terrainHeight(int colX, int colZ) {
		int cols = terrainColumns();
		if (terrain == null || colX < 0 || colZ < 0 || colX >= cols || colZ >= cols) {
			return 0;
		}
		return Math.max(0, Math.min(MAX_TERRAIN_HEIGHT, terrain[colZ * cols + colX]));
	}

	public void setTerrainHeight(int colX, int colZ, int height) {
		int cols = terrainColumns();
		if (colX < 0 || colZ < 0 || colX >= cols || colZ >= cols) {
			return;
		}
		int h = Math.max(0, Math.min(MAX_TERRAIN_HEIGHT, height));
		int[] arr = terrainArray();
		if (arr[colZ * cols + colX] != h) {
			arr[colZ * cols + colX] = h;
			touch();
		}
	}

	/** Terrain column containing the given world X/Z coordinate. */
	public int columnOf(float worldX) {
		return (int) Math.floor((worldX + size * 0.5f) / DEFAULT_TERRAIN_CELL);
	}

	/** Raises or lowers terrain around a world position with a square radius (in studs). */
	public void editTerrain(float worldX, float worldZ, int delta, int radiusStuds) {
		int cols = terrainColumns();
		int centerX = columnOf(worldX);
		int centerZ = columnOf(worldZ);
		int radiusCols = Math.max(0, (radiusStuds + DEFAULT_TERRAIN_CELL - 1) / DEFAULT_TERRAIN_CELL);
		for (int cz = centerZ - radiusCols; cz <= centerZ + radiusCols; cz++) {
			for (int cx = centerX - radiusCols; cx <= centerX + radiusCols; cx++) {
				if (cx < 0 || cz < 0 || cx >= cols || cz >= cols) {
					continue;
				}
				int h = Math.max(0, Math.min(MAX_TERRAIN_HEIGHT, terrainHeight(cx, cz) + delta));
				setTerrainHeight(cx, cz, h);
			}
		}
	}

	public int[] terrainCopy() {
		if (terrain == null) {
			return null;
		}
		return terrain.clone();
	}

	/** Ground height at world X/Z: baseplate top (0) or terrain column top. NaN outside the world. */
	public float groundHeightAt(float worldX, float worldZ) {
		float half = size * 0.5f;
		if (worldX < -half || worldX > half || worldZ < -half || worldZ > half) {
			return Float.NaN;
		}
		if (terrain == null) {
			return 0f;
		}
		int cols = terrainColumns();
		int cx = columnOf(worldX);
		int cz = columnOf(worldZ);
		if (cx < 0 || cz < 0 || cx >= cols || cz >= cols) {
			return 0f;
		}
		return terrain[cz * cols + cx];
	}

	// ------------------------------------------------------------------
	// Bricks
	// ------------------------------------------------------------------

	private Map<Integer, Brick> index() {
		if (byId == null) {
			byId = new LinkedHashMap<>();
			if (bricks != null) {
				for (Brick b : bricks) {
					if (b != null) {
						byId.put(b.id(), b);
					}
				}
			}
		}
		return byId;
	}

	public Collection<Brick> bricks() {
		return Collections.unmodifiableList(bricks);
	}

	public int brickCount() {
		return bricks.size();
	}

	public Brick brick(int id) {
		return index().get(id);
	}

	/** Validates and adds a brick, assigning a fresh id when {@code id <= 0}. */
	public Brick addBrick(Brick brick) {
		if (brick == null) {
			throw new IllegalArgumentException("brick is null");
		}
		if (bricks.size() >= MAX_BRICKS) {
			throw new IllegalArgumentException("world has reached the maximum of " + MAX_BRICKS + " bricks");
		}
		Map<Integer, Brick> idx = index();
		int id = brick.id();
		if (id <= 0 || idx.containsKey(id)) {
			id = nextBrickId;
			while (idx.containsKey(id)) {
				id++;
			}
		}
		Brick stored = brick.withId(id).sanitized();
		validateBrick(stored);
		bricks.add(stored);
		idx.put(id, stored);
		if (id >= nextBrickId) {
			nextBrickId = id + 1;
		}
		touch();
		return stored;
	}

	/** Replaces an existing brick. The id must exist and the new state must be valid. */
	public Brick updateBrick(Brick brick) {
		if (brick == null) {
			throw new IllegalArgumentException("brick is null");
		}
		Map<Integer, Brick> idx = index();
		if (!idx.containsKey(brick.id())) {
			throw new IllegalArgumentException("no brick with id " + brick.id());
		}
		Brick sanitized = brick.sanitized();
		validateBrick(sanitized);
		idx.put(sanitized.id(), sanitized);
		for (int i = 0; i < bricks.size(); i++) {
			if (bricks.get(i).id() == sanitized.id()) {
				bricks.set(i, sanitized);
				break;
			}
		}
		touch();
		return sanitized;
	}

	public Brick removeBrick(int id) {
		Map<Integer, Brick> idx = index();
		Brick removed = idx.remove(id);
		if (removed != null) {
			bricks.removeIf(b -> b.id() == id);
			touch();
		}
		return removed;
	}

	public void clearBricks() {
		if (!bricks.isEmpty()) {
			bricks.clear();
			index().clear();
			touch();
		}
	}

	/** Validates a brick before it is accepted into the world. */
	public void validateBrick(Brick b) {
		if (!Float.isFinite(b.x()) || !Float.isFinite(b.y()) || !Float.isFinite(b.z())) {
			throw new IllegalArgumentException("brick position is not finite");
		}
		if (!validPosition(b.x(), b.y(), b.z())) {
			throw new IllegalArgumentException("brick position is outside the buildable area");
		}
		if (!Float.isFinite(b.sx()) || !Float.isFinite(b.sy()) || !Float.isFinite(b.sz())) {
			throw new IllegalArgumentException("brick size is not finite");
		}
		if (b.sx() < Brick.MIN_SIZE || b.sy() < Brick.MIN_SIZE || b.sz() < Brick.MIN_SIZE
			|| b.sx() > Brick.MAX_SIZE || b.sy() > Brick.MAX_SIZE || b.sz() > Brick.MAX_SIZE) {
			throw new IllegalArgumentException("brick size must be between " + Brick.MIN_SIZE + " and "
				+ Brick.MAX_SIZE + " studs");
		}
		if (b.rotation() < 0 || b.rotation() > 3) {
			throw new IllegalArgumentException("rotation must be 0..3");
		}
	}

	public boolean validPosition(float x, float y, float z) {
		if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) {
			return false;
		}
		float lateral = size + 256f;
		return Math.abs(x) <= lateral && Math.abs(z) <= lateral && y >= -64f && y <= 1024f;
	}

	// ------------------------------------------------------------------
	// Maintenance
	// ------------------------------------------------------------------

	/** Copies everything. The copy has its own revision counter starting at this world's revision. */
	public WorldData copy() {
		WorldData c = new WorldData();
		c.name = name();
		c.size = size;
		c.baseplateColor = baseplateColor();
		c.timeOfDay = timeOfDay();
		c.spawn = spawn();
		c.checkpoints = new ArrayList<>(checkpoints());
		c.terrain = terrain == null ? null : terrain.clone();
		c.bricks = new ArrayList<>();
		for (Brick b : bricks) {
			c.bricks.add(b.sanitized());
		}
		c.nextBrickId = nextBrickId;
		c.byId = null;
		c.revision = revision;
		return c;
	}

	/**
	 * Validates and repairs data that came from disk or the network. Never throws;
	 * invalid parts are dropped or reset to safe defaults.
	 */
	public void sanitize() {
		name = sanitizeName(name);
		size = clampSize(size);
		baseplateColor &= 0xFFFFFF;
		if (Float.isNaN(timeOfDay) || Float.isInfinite(timeOfDay)) {
			timeOfDay = DEFAULT_TIME_OF_DAY;
		} else {
			timeOfDay = timeOfDay % 24f;
			if (timeOfDay < 0) {
				timeOfDay += 24f;
			}
		}
		if (spawn == null || !validPosition(spawn.x(), spawn.y(), spawn.z())) {
			spawn = new SpawnPoint(0f, 0f, 0f, 0f);
		} else {
			spawn = new SpawnPoint(spawn.x(), spawn.y(), spawn.z(), spawn.yaw());
		}
		if (checkpoints == null) {
			checkpoints = new ArrayList<>();
		} else {
			List<Checkpoint> clean = new ArrayList<>();
			for (Checkpoint cp : checkpoints) {
				if (cp != null && clean.size() < MAX_CHECKPOINTS && validPosition(cp.x(), cp.y(), cp.z())) {
					clean.add(new Checkpoint(cp.name(), cp.x(), cp.y(), cp.z()));
				}
			}
			checkpoints = clean;
		}
		int cols = terrainColumns();
		if (terrain != null) {
			if (terrain.length != cols * cols) {
				int[] fixed = new int[cols * cols];
				int copy = Math.min(terrain.length, fixed.length);
				System.arraycopy(terrain, 0, fixed, 0, copy);
				terrain = fixed;
			}
			for (int i = 0; i < terrain.length; i++) {
				terrain[i] = Math.max(0, Math.min(MAX_TERRAIN_HEIGHT, terrain[i]));
			}
		}
		List<Brick> clean = new ArrayList<>();
		Map<Integer, Brick> idx = new LinkedHashMap<>();
		int maxId = 0;
		if (bricks != null) {
			for (Brick raw : bricks) {
				if (raw == null || clean.size() >= MAX_BRICKS) {
					continue;
				}
				Brick b = raw.sanitized();
				if (!validPosition(b.x(), b.y(), b.z())) {
					continue;
				}
				if (b.id() <= 0 || idx.containsKey(b.id())) {
					int fresh = Math.max(nextBrickId, maxId + 1);
					while (idx.containsKey(fresh)) {
						fresh++;
					}
					b = b.withId(fresh);
				}
				clean.add(b);
				idx.put(b.id(), b);
				maxId = Math.max(maxId, b.id());
			}
		}
		bricks = clean;
		byId = idx;
		nextBrickId = Math.max(Math.max(nextBrickId, maxId + 1), 1);
	}

	@Override
	public String toString() {
		return "World[" + name() + ", " + size + "x" + size + ", " + bricks.size() + " bricks]";
	}
}
