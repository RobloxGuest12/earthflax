package com.earthflax.common.world;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * Reads and writes {@code .efworld} files and converts worlds to/from the JSON
 * payload used by the multiplayer protocol.
 *
 * <p>An .efworld file is a single UTF-8 JSON object:
 * <pre>
 * { "format": "efworld", "version": "1", "name": ..., "size": ..., ... }
 * </pre>
 */
public final class WorldIO {

	public static final String FORMAT = "efworld";
	public static final String VERSION = "1";

	private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final Gson COMPACT = new GsonBuilder().disableHtmlEscaping().create();

	private WorldIO() {
	}

	public static void save(Path file, WorldData world) throws IOException {
		Path parent = file.toAbsolutePath().getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
			writer.write(toJson(world, true));
		}
		try {
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (java.nio.file.AtomicMoveNotSupportedException e) {
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	public static WorldData load(Path file) throws IOException {
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			JsonElement element = JsonParser.parseReader(reader);
			return fromJsonElement(element, file.toString());
		} catch (JsonSyntaxException | IllegalStateException | NumberFormatException e) {
			throw new IOException("not a valid .efworld file: " + file, e);
		}
	}

	/** Parses the JSON payload exchanged over the network or stored in a file. */
	public static WorldData fromJson(String json) throws IOException {
		try {
			return fromJsonElement(JsonParser.parseString(json), "network world payload");
		} catch (JsonSyntaxException | IllegalStateException | NumberFormatException e) {
			throw new IOException("malformed world payload", e);
		}
	}

	private static WorldData fromJsonElement(JsonElement element, String source) throws IOException {
		if (element == null || !element.isJsonObject()) {
			throw new IOException("not an .efworld document: " + source);
		}
		JsonObject root = element.getAsJsonObject();
		JsonElement format = root.get("format");
		if (format == null || !format.isJsonPrimitive() || !FORMAT.equals(format.getAsString())) {
			throw new IOException("not an .efworld document: " + source);
		}
		WorldData world = COMPACT.fromJson(root, WorldData.class);
		if (world == null) {
			throw new IOException("empty world document: " + source);
		}
		world.sanitize();
		return world;
	}

	/** Parses a bare world JSON object (without the .efworld envelope), e.g. embedded in a project. */
	public static WorldData worldFromTree(JsonElement element) throws IOException {
		if (element == null || !element.isJsonObject()) {
			throw new IOException("missing world object");
		}
		try {
			WorldData world = COMPACT.fromJson(element, WorldData.class);
			if (world == null) {
				throw new IOException("empty world object");
			}
			world.sanitize();
			return world;
		} catch (JsonSyntaxException | IllegalStateException | NumberFormatException e) {
			throw new IOException("malformed embedded world: " + e.getMessage(), e);
		}
	}

	/** Serializes a world as a bare JSON object (no envelope), for embedding in projects. */
	public static JsonObject toTree(WorldData world) {
		return COMPACT.toJsonTree(world).getAsJsonObject();
	}

	public static String toJson(WorldData world) {
		return toJson(world, false);
	}

	public static String toJson(WorldData world, boolean pretty) {
		Gson gson = pretty ? PRETTY : COMPACT;
		JsonObject root = new JsonObject();
		root.addProperty("format", FORMAT);
		root.addProperty("version", VERSION);
		JsonObject body = gson.toJsonTree(world).getAsJsonObject();
		for (String key : body.keySet()) {
			root.add(key, body.get(key));
		}
		return gson.toJson(root);
	}

	/** Lightweight listing of the worlds in a directory, newest first. */
	public static List<WorldSummary> list(Path worldsDir) throws IOException {
		List<WorldSummary> result = new ArrayList<>();
		if (worldsDir == null || !Files.isDirectory(worldsDir)) {
			return result;
		}
		try (Stream<Path> stream = Files.list(worldsDir)) {
			for (Path p : stream.filter(Files::isRegularFile).filter(p -> p.getFileName().toString().endsWith(".efworld"))
				.toList()) {
				try {
					WorldData w = load(p);
					long modified = Files.getLastModifiedTime(p).toMillis();
					result.add(new WorldSummary(p, w.name(), w.size(), w.brickCount(), w.checkpoints().size(),
						w.terrainEnabled(), modified));
				} catch (IOException | RuntimeException ignored) {
					// Skip unreadable world files when listing.
				}
			}
		}
		result.sort(Comparator.comparingLong(WorldSummary::modifiedMillis).reversed());
		return result;
	}

	/** Summary information for one world file used in menus and browsers. */
	public record WorldSummary(Path file, String name, int size, int bricks, int checkpoints, boolean terrain,
		long modifiedMillis) {

		public String fileName() {
			return file == null ? "" : file.getFileName().toString();
		}

		public String slug() {
			String n = file == null ? "" : file.getFileName().toString();
			return n.endsWith(".efworld") ? n.substring(0, n.length() - ".efworld".length()) : n;
		}
	}
}
