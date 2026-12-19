package com.earthflax.common.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Manifest for a saved world ({@code .efworld} file).
 *
 * <p>The world format is a single JSON document. Phase 7 will add the block
 * data section; right now the manifest records what a world is so files can
 * be created, listed and transferred.
 */
public final class WorldManifest {

	public static final String FORMAT_VERSION = "1";

	private static final Gson GSON = new GsonBuilder().create();

	private String name;
	private int sizeBlocks = 128;
	private String terrain = "baseplate";
	private long seed = 0L;
	private Instant createdAt;
	private Instant modifiedAt;
	private final List<String> notes = new ArrayList<>();

	public WorldManifest() {
		this.createdAt = Instant.now();
		this.modifiedAt = createdAt;
	}

	public WorldManifest(String name, int sizeBlocks) {
		this();
		this.name = name;
		this.sizeBlocks = sizeBlocks;
	}

	public String name() {
		return name;
	}

	public void name(String name) {
		this.name = name;
	}

	public int sizeBlocks() {
		return sizeBlocks;
	}

	public void sizeBlocks(int size) {
		this.sizeBlocks = Math.max(16, Math.min(4096, size));
	}

	public String terrain() {
		return terrain;
	}

	public void terrain(String terrain) {
		this.terrain = terrain;
	}

	public long seed() {
		return seed;
	}

	public void seed(long seed) {
		this.seed = seed;
	}

	public Instant createdAt() {
		return createdAt;
	}

	public Instant modifiedAt() {
		return modifiedAt;
	}

	public void touch() {
		this.modifiedAt = Instant.now();
	}

	public List<String> notes() {
		return notes;
	}

	/** Creates the manifest file on disk. */
	public static WorldManifest create(Path file, String name, int sizeBlocks) throws IOException {
		WorldManifest manifest = new WorldManifest(name, sizeBlocks);
		save(file, manifest);
		return manifest;
	}

	public static void save(Path file, WorldManifest manifest) throws IOException {
		Objects.requireNonNull(manifest, "manifest");
		Files.createDirectories(file.getParent());
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		try (Writer writer = Files.newBufferedWriter(tmp)) {
			JsonObject root = new JsonObject();
			root.addProperty("format", "efworld");
			root.addProperty("version", FORMAT_VERSION);
			manifest.writeInto(root);
			writer.write(GSON.toJson(root));
		}
		Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	public static WorldManifest load(Path file) throws IOException {
		try (Reader reader = Files.newBufferedReader(file)) {
			JsonElement element = JsonParser.parseReader(reader);
			JsonObject root = element.isJsonObject() ? element.getAsJsonObject() : null;
			if (root == null || !"efworld".equals(string(root, "format"))) {
				throw new IOException("not an .efworld file: " + file);
			}
			WorldManifest manifest = new WorldManifest();
			manifest.name = string(root, "name");
			manifest.sizeBlocks = root.has("size") ? root.get("size").getAsInt() : 128;
			manifest.terrain = string(root, "terrain") == null ? "baseplate" : string(root, "terrain");
			manifest.seed = root.has("seed") ? root.get("seed").getAsLong() : 0L;
			manifest.createdAt = parseInstant(string(root, "createdAt"), Instant.now());
			manifest.modifiedAt = parseInstant(string(root, "modifiedAt"), manifest.createdAt);
			if (root.has("notes") && root.get("notes").isJsonArray()) {
				for (JsonElement note : root.getAsJsonArray("notes")) {
					manifest.notes.add(note.getAsString());
				}
			}
			return manifest;
		}
	}

	private void writeInto(JsonObject root) {
		root.addProperty("name", name == null ? "" : name);
		root.addProperty("size", sizeBlocks);
		root.addProperty("terrain", terrain);
		root.addProperty("seed", seed);
		root.addProperty("createdAt", createdAt.toString());
		root.addProperty("modifiedAt", modifiedAt.toString());
		var notes = new com.google.gson.JsonArray();
		for (String note : this.notes) {
			notes.add(note);
		}
		root.add("notes", notes);
	}

	private static String string(JsonObject root, String key) {
		return root.has(key) && !root.get(key).isJsonNull() ? root.get(key).getAsString() : null;
	}

	private static Instant parseInstant(String value, Instant fallback) {
		if (value == null) {
			return fallback;
		}
		try {
			return Instant.parse(value);
		} catch (RuntimeException e) {
			return fallback;
		}
	}

	@Override
	public String toString() {
		return "World[" + name + " " + sizeBlocks + "x" + sizeBlocks + " " + terrain + "]";
	}
}
