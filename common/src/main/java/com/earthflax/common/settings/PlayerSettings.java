package com.earthflax.common.settings;

import com.earthflax.common.paths.EarthflaxPaths;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Local player preferences, persisted next to the identity file.
 *
 * <p>Defaults mirror the classic retro feel: third-person camera, studded
 * green baseplate worlds, moderate graphics.
 */
public final class PlayerSettings {

	private final Path file;
	private final Gson gson;

	// General
	private String lastUsernameNote = "";

	// Camera / controls
	private int cameraMode = 1; // 0 = first person, 1 = third person
	private boolean invertY = false;
	private int mouseSensitivity = 10; // 1..100
	private int viewDistanceBlocks = 100;

	// World defaults
	private String defaultWorld = "baseplate";
	private boolean showGrid = true;
	private int gridSnapSize = 1; // studs

	// Graphics
	private int renderQuality = 1; // 0 low, 1 medium, 2 high
	private boolean shadows = true;
	private int dayNightCycleSpeedMinutes = 60; // 0 = fixed day

	// Audio
	private int musicVolume = 50;
	private int sfxVolume = 100;

	// Networking
	private int connectTimeoutSeconds = 10;
	private boolean allowPublicServerDiscovery = false;

	// UI
	private boolean coloredOutput = true;

	public PlayerSettings(Path file) {
		this.file = file;
		this.gson = new GsonBuilder().setPrettyPrinting().create();
	}

	public PlayerSettings(EarthflaxPaths paths) {
		this(paths.settingsFile());
	}

	public PlayerSettings load() {
		if (!Files.isRegularFile(file)) {
			return this;
		}
		try (Reader reader = Files.newBufferedReader(file)) {
			Record record = gson.fromJson(reader, Record.class);
			if (record != null) {
				apply(record);
			}
		} catch (IOException | RuntimeException e) {
			// Corrupt settings fall back to defaults rather than breaking launch.
		}
		return this;
	}

	public void save() throws IOException {
		Files.createDirectories(file.getParent());
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		try (Writer writer = Files.newBufferedWriter(tmp)) {
			gson.toJson(record(), writer);
		}
		Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	public int cameraMode() {
		return cameraMode;
	}

	public void setCameraMode(int cameraMode) {
		this.cameraMode = cameraMode;
	}

	public boolean invertY() {
		return invertY;
	}

	public void setInvertY(boolean invertY) {
		this.invertY = invertY;
	}

	public int mouseSensitivity() {
		return mouseSensitivity;
	}

	public void setMouseSensitivity(int v) {
		this.mouseSensitivity = Math.max(1, Math.min(100, v));
	}

	public int viewDistanceBlocks() {
		return viewDistanceBlocks;
	}

	public void setViewDistanceBlocks(int v) {
		this.viewDistanceBlocks = Math.max(20, Math.min(400, v));
	}

	public String defaultWorld() {
		return defaultWorld;
	}

	public void setDefaultWorld(String defaultWorld) {
		this.defaultWorld = defaultWorld;
	}

	public boolean showGrid() {
		return showGrid;
	}

	public void setShowGrid(boolean showGrid) {
		this.showGrid = showGrid;
	}

	public int gridSnapSize() {
		return gridSnapSize;
	}

	public void setGridSnapSize(int studs) {
		this.gridSnapSize = Math.max(1, Math.min(8, studs));
	}

	public int renderQuality() {
		return renderQuality;
	}

	public void setRenderQuality(int q) {
		this.renderQuality = Math.max(0, Math.min(2, q));
	}

	public boolean shadows() {
		return shadows;
	}

	public void setShadows(boolean shadows) {
		this.shadows = shadows;
	}

	public int dayNightCycleSpeedMinutes() {
		return dayNightCycleSpeedMinutes;
	}

	public void setDayNightCycleSpeedMinutes(int m) {
		this.dayNightCycleSpeedMinutes = Math.max(0, m);
	}

	public int musicVolume() {
		return musicVolume;
	}

	public void setMusicVolume(int v) {
		this.musicVolume = Math.max(0, Math.min(100, v));
	}

	public int sfxVolume() {
		return sfxVolume;
	}

	public void setSfxVolume(int v) {
		this.sfxVolume = Math.max(0, Math.min(100, v));
	}

	public int connectTimeoutSeconds() {
		return connectTimeoutSeconds;
	}

	public void setConnectTimeoutSeconds(int s) {
		this.connectTimeoutSeconds = Math.max(1, Math.min(120, s));
	}

	public boolean allowPublicServerDiscovery() {
		return allowPublicServerDiscovery;
	}

	public void setAllowPublicServerDiscovery(boolean allow) {
		this.allowPublicServerDiscovery = allow;
	}

	public boolean coloredOutput() {
		return coloredOutput;
	}

	public void setColoredOutput(boolean coloredOutput) {
		this.coloredOutput = coloredOutput;
	}

	private Record record() {
		return new Record(cameraMode, invertY, mouseSensitivity, viewDistanceBlocks, defaultWorld,
			showGrid, gridSnapSize, renderQuality, shadows, dayNightCycleSpeedMinutes,
			musicVolume, sfxVolume, connectTimeoutSeconds, allowPublicServerDiscovery, coloredOutput);
	}

	private void apply(Record r) {
		this.cameraMode = r.cameraMode;
		this.invertY = r.invertY;
		this.mouseSensitivity = r.mouseSensitivity;
		this.viewDistanceBlocks = r.viewDistanceBlocks;
		this.defaultWorld = r.defaultWorld;
		this.showGrid = r.showGrid;
		this.gridSnapSize = r.gridSnapSize;
		this.renderQuality = r.renderQuality;
		this.shadows = r.shadows;
		this.dayNightCycleSpeedMinutes = r.dayNightCycleSpeedMinutes;
		this.musicVolume = r.musicVolume;
		this.sfxVolume = r.sfxVolume;
		this.connectTimeoutSeconds = r.connectTimeoutSeconds;
		this.allowPublicServerDiscovery = r.allowPublicServerDiscovery;
		this.coloredOutput = r.coloredOutput;
	}

	private record Record(int cameraMode, boolean invertY, int mouseSensitivity, int viewDistanceBlocks,
		String defaultWorld, boolean showGrid, int gridSnapSize, int renderQuality, boolean shadows,
		int dayNightCycleSpeedMinutes, int musicVolume, int sfxVolume, int connectTimeoutSeconds,
		boolean allowPublicServerDiscovery, boolean coloredOutput) {
	}
}
