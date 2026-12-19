package com.earthflax.common.world;

/**
 * Classic building materials. Water is non-solid (players can walk through
 * it); every other material is a solid collider and casts shadows.
 */
public enum Material {

	PLASTIC(0, "Plastic", 0xC63C2F, true, 1.0f),
	GRASS(1, "Grass", 0x4C9A2A, true, 1.0f),
	WOOD(2, "Wood", 0x9A6B3F, true, 1.0f),
	METAL(3, "Metal", 0x8C949E, true, 1.0f),
	WATER(4, "Water", 0x2E86D1, false, 0.72f),
	SAND(5, "Sand", 0xE0CF8A, true, 1.0f);

	private final int id;
	private final String displayName;
	private final int defaultColor;
	private final boolean solid;
	private final float alpha;

	Material(int id, String displayName, int defaultColor, boolean solid, float alpha) {
		this.id = id;
		this.displayName = displayName;
		this.defaultColor = defaultColor;
		this.solid = solid;
		this.alpha = alpha;
	}

	public int id() {
		return id;
	}

	public String displayName() {
		return displayName;
	}

	public int defaultColor() {
		return defaultColor;
	}

	public boolean solid() {
		return solid;
	}

	public float alpha() {
		return alpha;
	}

	/** Stable lowercase id used in configuration and scripts. */
	public String key() {
		return name().toLowerCase();
	}

	public static Material fromId(int id) {
		for (Material m : values()) {
			if (m.id == id) {
				return m;
			}
		}
		return PLASTIC;
	}

	public static Material fromKey(String key) {
		if (key == null) {
			return PLASTIC;
		}
		String normalized = key.trim().toLowerCase();
		for (Material m : values()) {
			if (m.key().equals(normalized)) {
				return m;
			}
		}
		return PLASTIC;
	}
}
