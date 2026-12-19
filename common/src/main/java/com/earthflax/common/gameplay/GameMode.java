package com.earthflax.common.gameplay;

import java.util.Locale;

/** Built-in genre presets. Creators can extend these with scripts and rules. */
public enum GameMode {

	SANDBOX("sandbox", "Sandbox", "Free building and hanging out on a classic baseplate."),
	OBBY("obby", "Obby", "Jump across obstacles and reach the checkpoints."),
	TYCOON("tycoon", "Tycoon", "Collect cash, buy upgrades and grow your base."),
	RACING("racing", "Racing", "Drive or run through checkpoints and beat the timer."),
	SURVIVAL("survival", "Survival", "Stay alive, gather resources and outlast the hazards."),
	ADVENTURE("adventure", "Adventure", "Explore a story world and complete objectives."),
	BUILDING("building", "Building", "Competitive or cooperative building challenges."),
	MINIGAME("minigame", "Minigame", "Short rounds of classic party games.");

	private final String id;
	private final String displayName;
	private final String description;

	GameMode(String id, String displayName, String description) {
		this.id = id;
		this.displayName = displayName;
		this.description = description;
	}

	public String id() {
		return id;
	}

	public String displayName() {
		return displayName;
	}

	public String description() {
		return description;
	}

	public static GameMode fromId(String id) {
		if (id == null) {
			return SANDBOX;
		}
		String normalized = id.trim().toLowerCase(Locale.ROOT);
		for (GameMode mode : values()) {
			if (mode.id.equals(normalized) || mode.name().equalsIgnoreCase(normalized)) {
				return mode;
			}
		}
		return SANDBOX;
	}
}
