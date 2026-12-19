package com.earthflax.common.project;

import com.earthflax.common.gameplay.GameMode;
import com.earthflax.common.world.WorldData;
import com.earthflax.common.world.WorldIO;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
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
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * An earthflax game project ({@code .efx}): metadata plus an embedded world.
 * Projects are what earthflax Studio edits and what the Game Browser lists.
 */
public final class ProjectFile {

	public static final String FORMAT = "efx";
	public static final String VERSION = "1";
	public static final String EXTENSION = ".efx";

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	private String name = "Untitled Game";
	private String description = "";
	private String author = "";
	private String authorId = "";
	private String gameMode = GameMode.SANDBOX.id();
	private final List<String> tags = new ArrayList<>();
	private String createdAt = Instant.now().toString();
	private String modifiedAt = createdAt;
	private transient WorldData world = new WorldData();

	public ProjectFile() {
	}

	public static ProjectFile create(String name, String author, String authorId, WorldData world) {
		ProjectFile p = new ProjectFile();
		p.name = sanitize(name, 48, "Untitled Game");
		p.author = sanitize(author, 32, "");
		p.authorId = sanitize(authorId, 64, "");
		p.world = world == null ? new WorldData(p.name, WorldData.DEFAULT_SIZE) : world;
		if (p.world.name() == null || p.world.name().isBlank()) {
			p.world.name(p.name);
		}
		p.gameMode = GameMode.SANDBOX.id();
		return p;
	}

	public static String slugify(String name) {
		String slug = name == null ? "" : name.trim().toLowerCase().replaceAll("[^a-z0-9]+", "-");
		slug = slug.replaceAll("^-+|-+$", "");
		return slug.isEmpty() ? "game" : (slug.length() > 40 ? slug.substring(0, 40) : slug);
	}

	public String name() {
		return name;
	}

	public void name(String name) {
		this.name = sanitize(name, 48, "Untitled Game");
	}

	public String description() {
		return description;
	}

	public void description(String description) {
		this.description = sanitize(description, 400, "");
	}

	public String author() {
		return author;
	}

	public void author(String author) {
		this.author = sanitize(author, 32, "");
	}

	public String authorId() {
		return authorId;
	}

	public void authorId(String authorId) {
		this.authorId = sanitize(authorId, 64, "");
	}

	public String gameMode() {
		return gameMode;
	}

	public void gameMode(String gameMode) {
		this.gameMode = GameMode.fromId(gameMode).id();
	}

	public List<String> tags() {
		return List.copyOf(tags);
	}

	public void setTags(List<String> newTags) {
		tags.clear();
		if (newTags != null) {
			for (String t : newTags) {
				String clean = sanitize(t, 16, "").toLowerCase();
				if (!clean.isEmpty() && tags.size() < 8 && !tags.contains(clean)) {
					tags.add(clean);
				}
			}
		}
	}

	public Instant createdAt() {
		return parseInstant(createdAt, Instant.EPOCH);
	}

	public Instant modifiedAt() {
		return parseInstant(modifiedAt, Instant.EPOCH);
	}

	public WorldData world() {
		return world;
	}

	public void world(WorldData world) {
		this.world = world == null ? new WorldData(name, WorldData.DEFAULT_SIZE) : world;
	}

	public void touch() {
		this.modifiedAt = Instant.now().toString();
	}

	public void save(Path file) throws IOException {
		Path parent = file.toAbsolutePath().getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		JsonObject root = new JsonObject();
		root.addProperty("format", FORMAT);
		root.addProperty("version", VERSION);
		root.addProperty("name", name);
		root.addProperty("description", description);
		root.addProperty("author", author);
		root.addProperty("authorId", authorId);
		root.addProperty("gameMode", gameMode);
		JsonArray tagArray = new JsonArray();
		for (String t : tags) {
			tagArray.add(t);
		}
		root.add("tags", tagArray);
		root.addProperty("createdAt", createdAt);
		root.addProperty("modifiedAt", modifiedAt == null ? Instant.now().toString() : modifiedAt);
		root.add("world", WorldIO.toTree(world));
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
			writer.write(GSON.toJson(root));
		}
		try {
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (java.nio.file.AtomicMoveNotSupportedException e) {
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	public static ProjectFile load(Path file) throws IOException {
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			JsonElement element = JsonParser.parseReader(reader);
			if (element == null || !element.isJsonObject()) {
				throw new IOException("not an .efx project: " + file);
			}
			JsonObject root = element.getAsJsonObject();
			if (!root.has("format") || !FORMAT.equals(root.get("format").getAsString())) {
				throw new IOException("not an .efx project: " + file);
			}
			ProjectFile p = new ProjectFile();
			p.name = sanitize(string(root, "name"), 48, "Untitled Game");
			p.description = sanitize(string(root, "description"), 400, "");
			p.author = sanitize(string(root, "author"), 32, "");
			p.authorId = sanitize(string(root, "authorId"), 64, "");
			p.gameMode = GameMode.fromId(string(root, "gameMode")).id();
			if (root.has("tags") && root.get("tags").isJsonArray()) {
				List<String> list = new ArrayList<>();
				for (JsonElement tag : root.getAsJsonArray("tags")) {
					if (tag.isJsonPrimitive()) {
						list.add(tag.getAsString());
					}
				}
				p.setTags(list);
			}
			p.createdAt = string(root, "createdAt") == null ? Instant.now().toString() : string(root, "createdAt");
			p.modifiedAt = string(root, "modifiedAt") == null ? p.createdAt : string(root, "modifiedAt");
			p.world = root.has("world") ? WorldIO.worldFromTree(root.get("world")) : new WorldData(p.name, WorldData.DEFAULT_SIZE);
			return p;
		} catch (JsonSyntaxException | IllegalStateException e) {
			throw new IOException("not a valid .efx project: " + file, e);
		}
	}

	/** Lists every readable .efx file in a directory (non-recursive). */
	public static List<Path> list(Path dir) throws IOException {
		List<Path> result = new ArrayList<>();
		if (dir == null || !Files.isDirectory(dir)) {
			return result;
		}
		try (Stream<Path> stream = Files.list(dir)) {
			stream.filter(Files::isRegularFile)
				.filter(p -> p.getFileName().toString().toLowerCase().endsWith(EXTENSION))
				.forEach(result::add);
		}
		result.sort(Comparator.comparing(p -> p.getFileName().toString().toLowerCase()));
		return result;
	}

	private static String string(JsonObject root, String key) {
		return root.has(key) && root.get(key).isJsonPrimitive() ? root.get(key).getAsString() : null;
	}

	private static String sanitize(String value, int max, String fallback) {
		if (value == null) {
			return fallback;
		}
		String v = value.replace('\n', ' ').replace('\r', ' ').trim();
		if (v.isEmpty()) {
			return fallback;
		}
		return v.length() > max ? v.substring(0, max) : v;
	}

	private static Instant parseInstant(String value, Instant fallback) {
		try {
			return value == null ? fallback : Instant.parse(value);
		} catch (RuntimeException e) {
			return fallback;
		}
	}

	@Override
	public String toString() {
		return "Project[" + name + " (" + gameMode + ") " + world + "]";
	}
}
