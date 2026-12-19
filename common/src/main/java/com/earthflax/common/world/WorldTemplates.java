package com.earthflax.common.world;

import com.earthflax.common.paths.EarthflaxPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Built-in starter worlds. Templates are ordinary {@link WorldData} builders
 * so the same code can be used by the CLI, the hoster and tests.
 */
public final class WorldTemplates {

	public static final String BASEPLATE = "baseplate";
	public static final String STARTER = "starter";
	public static final String OBBY = "obby";
	public static final String SHOWCASE = "showcase";

	public static final List<String> ALL = List.of(BASEPLATE, STARTER, OBBY, SHOWCASE);

	private WorldTemplates() {
	}

	public static String description(String template) {
		return switch (template == null ? "" : template) {
			case STARTER -> "Baseplate with a small classic starter build (pillars, roof, steps).";
			case OBBY -> "A floating obstacle course with checkpoints and a finish pad.";
			case SHOWCASE -> "A sampler of every material and a rainbow of classic brick colors.";
			default -> "The classic empty green studded baseplate.";
		};
	}

	public static WorldData create(String template) {
		return switch (template == null ? BASEPLATE : template) {
			case STARTER -> starter();
			case OBBY -> obby();
			case SHOWCASE -> showcase();
			default -> new WorldData("baseplate", WorldData.DEFAULT_SIZE);
		};
	}

	/** Writes a template into {@code worldsDir/<template>.efworld} unless it already exists. */
	public static Path ensureTemplate(EarthflaxPaths paths, String template) throws IOException {
		String id = template == null ? BASEPLATE : template;
		Path file = paths.worldFile(id);
		if (!Files.isRegularFile(file)) {
			WorldData world = create(id);
			world.name(id);
			WorldIO.save(file, world);
		}
		return file;
	}

	public static WorldData starter() {
		WorldData w = new WorldData("starter", 128);
		w.spawn(new SpawnPoint(0f, 0f, 14f, 0f));
		// Classic little pavilion: four pillars, a roof slab and a few accent bricks.
		int pillarColor = 0xE8E2D0;
		float[][] pillars = {{-6, -6}, {6, -6}, {-6, -10}, {6, -10}};
		for (float[] p : pillars) {
			w.addBrick(new Brick(0, p[0], 5f, p[1], 2f, 10f, 2f, 0, pillarColor, Material.PLASTIC));
		}
		w.addBrick(new Brick(0, 0f, 11f, -8f, 16f, 2f, 8f, 0, 0xC63C2F, Material.PLASTIC));
		w.addBrick(new Brick(0, 0f, 0.5f, 2f, 8f, 1f, 3f, 0, 0xE8E2D0, Material.PLASTIC));
		w.addBrick(new Brick(0, 0f, 1.5f, 4.5f, 6f, 1f, 2f, 0, 0xE8E2D0, Material.PLASTIC));
		w.addBrick(new Brick(0, 9f, 1f, -2f, 2f, 2f, 2f, 0, 0x2B5CFF, Material.PLASTIC));
		w.addBrick(new Brick(0, -9f, 1f, -2f, 2f, 2f, 2f, 0, 0xF2C230, Material.PLASTIC));
		w.addBrick(new Brick(0, 0f, 0.25f, -14f, 10f, 0.5f, 6f, 0, 0x9A6B3F, Material.WOOD));
		return w;
	}

	public static WorldData obby() {
		WorldData w = new WorldData("obby", 128);
		w.spawn(new SpawnPoint(0f, 1f, 0f, 0f));
		w.addBrick(new Brick(0, 0f, 0.5f, 0f, 12f, 1f, 12f, 0, 0x4C9A2A, Material.GRASS));
		int[] colors = {0xC63C2F, 0xF2C230, 0x2B5CFF, 0x8E44AD, 0x16A085, 0xE67E22, 0xE8E2D0};
		int stages = 7;
		for (int i = 0; i < stages; i++) {
			float z = -(14f + i * 12f);
			float x = (i % 2 == 0) ? 3f : -3f;
			float y = 1f + i * 2f;
			w.addBrick(new Brick(0, x, y, z, 6f, 1f, 6f, 0, colors[i % colors.length], Material.PLASTIC));
			w.addCheckpoint(new Checkpoint("Stage " + (i + 1), x, y + 0.5f, z));
		}
		w.addBrick(new Brick(0, 0f, 1f + stages * 2f, -(14f + stages * 12f), 12f, 1f, 12f, 0, 0xF2C230, Material.METAL));
		w.addCheckpoint(new Checkpoint("Finish", 0f, 1.5f + stages * 2f, -(14f + stages * 12f)));
		// A couple of stepping stones between the start and the first stage.
		w.addBrick(new Brick(0, -2f, 0.5f, -7f, 3f, 1f, 3f, 0, 0xE8E2D0, Material.PLASTIC));
		w.addBrick(new Brick(0, 1f, 1.5f, -10.5f, 3f, 1f, 3f, 0, 0xE8E2D0, Material.PLASTIC));
		return w;
	}

	public static WorldData showcase() {
		WorldData w = new WorldData("showcase", 128);
		w.spawn(new SpawnPoint(0f, 0f, 12f, 0f));
		Material[] mats = {Material.PLASTIC, Material.GRASS, Material.WOOD, Material.METAL, Material.WATER, Material.SAND};
		for (int i = 0; i < mats.length; i++) {
			float x = -15f + i * 6f;
			w.addBrick(new Brick(0, x, 2f, 0f, 4f, 4f, 4f, 0, mats[i].defaultColor(), mats[i]));
		}
		int[] palette = {0xC63C2F, 0xE67E22, 0xF2C230, 0x4C9A2A, 0x16A085, 0x2B5CFF, 0x8E44AD, 0xE8E2D0, 0x5D5D5D};
		for (int i = 0; i < palette.length; i++) {
			float x = -16f + i * 4f;
			w.addBrick(new Brick(0, x, 0.75f, -8f, 3f, 1.5f, 3f, 0, palette[i], Material.PLASTIC));
		}
		// A little stepped "terrain" hill behind the bricks.
		for (int cx = 0; cx < w.terrainColumns(); cx++) {
			for (int cz = 0; cz < w.terrainColumns(); cz++) {
				float wx = (cx + 0.5f) * WorldData.DEFAULT_TERRAIN_CELL - w.size() * 0.5f;
				float wz = (cz + 0.5f) * WorldData.DEFAULT_TERRAIN_CELL - w.size() * 0.5f;
				float d = (float) Math.sqrt(wx * wx + (wz + 26f) * (wz + 26f));
				int h = Math.max(0, Math.min(10, (int) Math.round(12f - d * 0.45f)));
				if (h > 0) {
					w.setTerrainHeight(cx, cz, h);
				}
			}
		}
		return w;
	}
}
