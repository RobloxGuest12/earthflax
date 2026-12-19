package com.earthflax.server.hoster;

import com.earthflax.common.server.ServerConfig;
import com.earthflax.common.server.ServerSecrets;
import com.earthflax.server.BanList;
import com.earthflax.server.TrustStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * One hosted server configuration on disk:
 *
 * <pre>
 * servers/config/&lt;id&gt;/
 *   server.properties     public configuration (name, port, world, ...)
 *   secrets.properties    PBKDF2 password hash + Ed25519 signing key (never share)
 *   bans.json             persistent ban list
 *   trusted.json          trusted Player IDs
 *   worlds/&lt;name&gt;.efworld the server's own copy of its world
 * </pre>
 */
public final class ServerProfile {

	private final String id;
	private final Path dir;
	private final ServerConfig config;
	private final ServerSecrets secrets;
	private final BanList bans;
	private final TrustStore trusted;

	private ServerProfile(String id, Path dir, ServerConfig config, ServerSecrets secrets, BanList bans, TrustStore trusted) {
		this.id = id;
		this.dir = dir;
		this.config = config;
		this.secrets = secrets;
		this.bans = bans;
		this.trusted = trusted;
	}

	/** Loads an existing profile directory (or creates missing helper files). */
	public static ServerProfile load(Path dir) throws IOException {
		Path abs = dir.toAbsolutePath().normalize();
		String id = abs.getFileName() == null ? "server" : abs.getFileName().toString();
		Files.createDirectories(abs);
		Path configFile = abs.resolve(ServerConfig.FILE_NAME);
		ServerConfig config;
		if (Files.isRegularFile(configFile)) {
			config = ServerConfig.load(configFile);
		} else {
			config = ServerConfig.defaults();
			config.save(configFile);
		}
		ServerSecrets secrets = ServerSecrets.loadOrCreate(abs.resolve(ServerSecrets.FILE_NAME));
		BanList bans = new BanList(abs.resolve(BanList.FILE_NAME)).load();
		TrustStore trusted = new TrustStore(abs.resolve(TrustStore.FILE_NAME)).load();
		return new ServerProfile(id, abs, config, secrets, bans, trusted);
	}

	/** Creates a fresh profile directory with the given default configuration. */
	public static ServerProfile create(Path dir, ServerConfig initial) throws IOException {
		Path abs = dir.toAbsolutePath().normalize();
		Files.createDirectories(abs);
		Path configFile = abs.resolve(ServerConfig.FILE_NAME);
		ServerConfig config = initial == null ? ServerConfig.defaults() : initial;
		config.save(configFile);
		ServerSecrets secrets = ServerSecrets.loadOrCreate(abs.resolve(ServerSecrets.FILE_NAME));
		BanList bans = new BanList(abs.resolve(BanList.FILE_NAME)).load();
		TrustStore trusted = new TrustStore(abs.resolve(TrustStore.FILE_NAME)).load();
		String id = abs.getFileName() == null ? "server" : abs.getFileName().toString();
		return new ServerProfile(id, abs, config, secrets, bans, trusted);
	}

	public String id() {
		return id;
	}

	public Path dir() {
		return dir;
	}

	public ServerConfig config() {
		return config;
	}

	public ServerSecrets secrets() {
		return secrets;
	}

	public BanList bans() {
		return bans;
	}

	public TrustStore trusted() {
		return trusted;
	}

	public Path configFile() {
		return dir.resolve(ServerConfig.FILE_NAME);
	}

	public Path secretsFile() {
		return dir.resolve(ServerSecrets.FILE_NAME);
	}

	public Path worldsDir() {
		return dir.resolve("worlds");
	}

	/** The server's own copy of its world file, named after {@code config.world()}. */
	public Path worldFile() {
		String name = config.world().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_\\-]", "_");
		if (name.isEmpty()) {
			name = "baseplate";
		}
		return worldsDir().resolve(name + ".efworld");
	}

	public void saveConfig() throws IOException {
		config.save(configFile());
	}
}
