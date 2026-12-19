package com.earthflax.common.server;

import com.earthflax.common.networking.ServerAddress;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Readable server configuration, persisted as {@code server.properties}.
 *
 * <pre>
 * name=My earthflax Server
 * description=A classic sandbox world
 * port=27015
 * maxPlayers=20
 * passwordRequired=false
 * world=baseplate
 * motd=Welcome to earthflax!
 * gameMode=sandbox
 * autoSaveMinutes=5
 * whitelist=
 * blacklist=
 * </pre>
 *
 * <p>Passwords are never stored here; only {@link ServerSecrets} holds the
 * PBKDF2 hash. Whitelist and blacklist entries may be Player IDs (preferred,
 * stable) or usernames (convenient, but usernames can be changed locally).
 */
public final class ServerConfig {

	public static final String FILE_NAME = "server.properties";
	public static final int DEFAULT_PORT = ServerAddress.DEFAULT_PORT;
	public static final int MAX_PLAYERS_LIMIT = 200;

	private String name = "earthflax Server";
	private String description = "A classic earthflax world";
	private int port = DEFAULT_PORT;
	private int maxPlayers = 20;
	private boolean passwordRequired = false;
	private String world = "baseplate";
	private String motd = "Welcome to earthflax!";
	private String gameMode = "sandbox";
	private long autoSaveMinutes = 5;
	private boolean allowBuild = true;
	private boolean lanDiscovery = true;
	private boolean allowPublicListing = false;
	private final TreeSet<String> whitelist = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
	private final TreeSet<String> blacklist = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);

	public static ServerConfig defaults() {
		return new ServerConfig();
	}

	public String name() {
		return name;
	}

	public void name(String name) {
		this.name = cleanLine(name, 48);
		if (this.name.isEmpty()) {
			this.name = "earthflax Server";
		}
	}

	public String description() {
		return description;
	}

	public void description(String description) {
		this.description = cleanLine(description, 160);
	}

	public int port() {
		return port;
	}

	public void port(int port) {
		if (port < 1 || port > 65535) {
			throw new IllegalArgumentException("port must be 1..65535, got " + port);
		}
		this.port = port;
	}

	public int maxPlayers() {
		return maxPlayers;
	}

	public void maxPlayers(int maxPlayers) {
		this.maxPlayers = Math.max(1, Math.min(MAX_PLAYERS_LIMIT, maxPlayers));
	}

	public boolean passwordRequired() {
		return passwordRequired;
	}

	public void passwordRequired(boolean required) {
		this.passwordRequired = required;
	}

	public String world() {
		return world;
	}

	public void world(String world) {
		String w = world == null ? "" : world.trim();
		// World references are plain names or file names, never paths with traversal.
		if (w.isEmpty() || w.contains("..") || w.contains("/") || w.contains("\\") || w.length() > 80) {
			w = "baseplate";
		}
		this.world = w;
	}

	public String motd() {
		return motd;
	}

	public void motd(String motd) {
		this.motd = cleanLine(motd, 160);
	}

	public String gameMode() {
		return gameMode;
	}

	public void gameMode(String gameMode) {
		String g = gameMode == null ? "" : gameMode.trim().toLowerCase(Locale.ROOT);
		if (!g.matches("[a-z]{1,20}")) {
			g = "sandbox";
		}
		this.gameMode = g;
	}

	public long autoSaveMinutes() {
		return autoSaveMinutes;
	}

	public void autoSaveMinutes(long minutes) {
		this.autoSaveMinutes = Math.max(1, Math.min(1440, minutes));
	}

	public boolean allowBuild() {
		return allowBuild;
	}

	public void allowBuild(boolean allowBuild) {
		this.allowBuild = allowBuild;
	}

	public boolean lanDiscovery() {
		return lanDiscovery;
	}

	public void lanDiscovery(boolean lanDiscovery) {
		this.lanDiscovery = lanDiscovery;
	}

	public boolean allowPublicListing() {
		return allowPublicListing;
	}

	public void allowPublicListing(boolean allow) {
		this.allowPublicListing = allow;
	}

	public List<String> whitelist() {
		return List.copyOf(whitelist);
	}

	public void addWhitelistEntry(String entry) {
		String e = cleanEntry(entry);
		if (e != null) {
			whitelist.add(e);
		}
	}

	public boolean removeWhitelistEntry(String entry) {
		return whitelist.remove(entry == null ? "" : entry.trim()) || whitelist.removeIf(e -> e.equalsIgnoreCase(entry));
	}

	public List<String> blacklist() {
		return List.copyOf(blacklist);
	}

	public void addBlacklistEntry(String entry) {
		String e = cleanEntry(entry);
		if (e != null) {
			blacklist.add(e);
		}
	}

	public boolean removeBlacklistEntry(String entry) {
		return blacklist.remove(entry == null ? "" : entry.trim()) || blacklist.removeIf(e -> e.equalsIgnoreCase(entry));
	}

	/** True when a whitelist is configured; when set, only listed players may join. */
	public boolean isWhitelistEnabled() {
		return !whitelist.isEmpty();
	}

	/** True when the Player ID or username appears on the whitelist. */
	public boolean isWhitelisted(UUID playerId, String username) {
		return matches(whitelist, playerId, username);
	}

	/** True when the Player ID or username appears on the blacklist. */
	public boolean isBlacklisted(UUID playerId, String username) {
		return matches(blacklist, playerId, username);
	}

	private static boolean matches(Collection<String> entries, UUID playerId, String username) {
		String id = playerId == null ? null : playerId.toString();
		for (String entry : entries) {
			if (id != null && entry.equalsIgnoreCase(id)) {
				return true;
			}
			if (username != null && entry.equalsIgnoreCase(username.trim())) {
				return true;
			}
		}
		return false;
	}

	private static String cleanEntry(String entry) {
		if (entry == null) {
			return null;
		}
		String e = entry.trim();
		if (e.isEmpty() || e.length() > 64 || e.contains(",")) {
			return null;
		}
		return e;
	}

	private static String cleanLine(String value, int max) {
		if (value == null) {
			return "";
		}
		String v = value.replace('\n', ' ').replace('\r', ' ').trim();
		return v.length() > max ? v.substring(0, max) : v;
	}

	// ------------------------------------------------------------------
	// Properties file (de)serialization. Secrets are stored elsewhere.
	// ------------------------------------------------------------------

	public void save(Path file) throws IOException {
		Path parent = file.toAbsolutePath().getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		try (BufferedWriter writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
			writer.write("# earthflax server configuration\n");
			writeEntry(writer, "name", name);
			writeEntry(writer, "description", description);
			writeEntry(writer, "port", String.valueOf(port));
			writeEntry(writer, "maxPlayers", String.valueOf(maxPlayers));
			writeEntry(writer, "passwordRequired", String.valueOf(passwordRequired));
			writeEntry(writer, "world", world);
			writeEntry(writer, "motd", motd);
			writeEntry(writer, "gameMode", gameMode);
			writeEntry(writer, "autoSaveMinutes", String.valueOf(autoSaveMinutes));
			writeEntry(writer, "allowBuild", String.valueOf(allowBuild));
			writeEntry(writer, "lanDiscovery", String.valueOf(lanDiscovery));
			writeEntry(writer, "allowPublicListing", String.valueOf(allowPublicListing));
			writeEntry(writer, "whitelist", String.join(",", whitelist));
			writeEntry(writer, "blacklist", String.join(",", blacklist));
		}
		Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}

	private static void writeEntry(Writer writer, String key, String value) throws IOException {
		writer.write(key);
		writer.write('=');
		writer.write(escape(value == null ? "" : value));
		writer.write('\n');
	}

	private static String escape(String value) {
		StringBuilder sb = new StringBuilder(value.length() + 8);
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			switch (c) {
				case '\\' -> sb.append("\\\\");
				case '\n' -> sb.append("\\n");
				case '\r' -> sb.append("\\r");
				case '\t' -> sb.append("\\t");
				case '=', ':', '#', '!' -> sb.append('\\').append(c);
				default -> {
					if (c < 0x20 || c > 0x7E) {
						sb.append(String.format("\\u%04x", (int) c));
					} else {
						sb.append(c);
					}
				}
			}
		}
		return sb.toString();
	}

	public static ServerConfig load(Path file) throws IOException {
		Properties props = new Properties();
		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			props.load(reader);
		}
		ServerConfig config = new ServerConfig();
		config.name(props.getProperty("name", config.name));
		config.description(props.getProperty("description", config.description));
		config.port = clamp(parseInt(props, "port", DEFAULT_PORT), 1, 65535);
		config.maxPlayers = clamp(parseInt(props, "maxPlayers", 20), 1, MAX_PLAYERS_LIMIT);
		config.passwordRequired = Boolean.parseBoolean(props.getProperty("passwordRequired", "false").trim());
		config.world(props.getProperty("world", "baseplate"));
		config.motd(props.getProperty("motd", config.motd));
		config.gameMode(props.getProperty("gameMode", "sandbox"));
		config.autoSaveMinutes = clamp(parseLong(props, "autoSaveMinutes", 5), 1, 1440);
		config.allowBuild = Boolean.parseBoolean(props.getProperty("allowBuild", "true").trim());
		config.lanDiscovery = Boolean.parseBoolean(props.getProperty("lanDiscovery", "true").trim());
		config.allowPublicListing = Boolean.parseBoolean(props.getProperty("allowPublicListing", "false").trim());
		applyList(props.getProperty("whitelist", ""), config::addWhitelistEntry);
		applyList(props.getProperty("blacklist", ""), config::addBlacklistEntry);
		return config;
	}

	private static int parseInt(Properties p, String key, int fallback) {
		String v = p.getProperty(key);
		if (v == null) {
			return fallback;
		}
		try {
			return Integer.parseInt(v.trim());
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	private static long parseLong(Properties p, String key, long fallback) {
		String v = p.getProperty(key);
		if (v == null) {
			return fallback;
		}
		try {
			return Long.parseLong(v.trim());
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	private static int clamp(int v, int min, int max) {
		return Math.max(min, Math.min(max, v));
	}

	private static long clamp(long v, long min, long max) {
		return Math.max(min, Math.min(max, v));
	}

	private static void applyList(String csv, java.util.function.Consumer<String> sink) {
		if (csv == null || csv.isBlank()) {
			return;
		}
		for (String part : csv.split(",")) {
			if (!part.isBlank()) {
				sink.accept(part.trim());
			}
		}
	}

	@Override
	public String toString() {
		return "ServerConfig[" + name + " @ :" + port + " world=" + world + " mode=" + gameMode + "]";
	}

	/** A copy that can be mutated independently. */
	public ServerConfig copy() {
		ServerConfig c = new ServerConfig();
		c.name = name;
		c.description = description;
		c.port = port;
		c.maxPlayers = maxPlayers;
		c.passwordRequired = passwordRequired;
		c.world = world;
		c.motd = motd;
		c.gameMode = gameMode;
		c.autoSaveMinutes = autoSaveMinutes;
		c.allowBuild = allowBuild;
		c.lanDiscovery = lanDiscovery;
		c.allowPublicListing = allowPublicListing;
		c.whitelist.addAll(whitelist);
		c.blacklist.addAll(blacklist);
		return c;
	}
}
