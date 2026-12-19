package com.earthflax.common.world;

/** A named respawn checkpoint used by obby / adventure / racing worlds. */
public record Checkpoint(String name, float x, float y, float z) {

	public Checkpoint {
		name = name == null || name.isBlank() ? "Checkpoint" : name.trim();
	}
}
