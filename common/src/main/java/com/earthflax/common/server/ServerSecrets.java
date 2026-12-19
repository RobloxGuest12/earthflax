package com.earthflax.common.server;

import com.earthflax.common.security.IdentityCredential;
import com.earthflax.common.security.PasswordHasher;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.PublicKey;
import java.util.Properties;

/**
 * Per-server secrets: the PBKDF2 password hash and the Ed25519 key pair used
 * to sign identity credentials for trusted players.
 *
 * <p>Stored in {@code secrets.properties} next to {@code server.properties}
 * so the public configuration can be shared without leaking secrets.
 */
public final class ServerSecrets {

	public static final String FILE_NAME = "secrets.properties";
	private static final String KEY_PASSWORD = "passwordHash";
	private static final String KEY_PUBLIC = "signingPublicKey";
	private static final String KEY_PRIVATE = "signingPrivateKey";

	private final Path file;
	private String passwordHash;
	private KeyPair keyPair;

	private ServerSecrets(Path file) {
		this.file = file;
	}

	/** Loads the secrets file, creating a fresh signing key pair when necessary. */
	public static ServerSecrets loadOrCreate(Path file) throws IOException {
		ServerSecrets secrets = new ServerSecrets(file);
		boolean dirty = false;
		Properties props = new Properties();
		if (Files.isRegularFile(file)) {
			try (Reader reader = Files.newBufferedReader(file)) {
				props.load(reader);
			}
			secrets.passwordHash = props.getProperty(KEY_PASSWORD);
			String pub = props.getProperty(KEY_PUBLIC);
			String priv = props.getProperty(KEY_PRIVATE);
			if (pub != null && priv != null) {
				try {
					PublicKey publicKey = IdentityCredential.decodePublicKey(pub);
					secrets.keyPair = new KeyPair(publicKey, IdentityCredential.decodePrivateKey(priv));
				} catch (GeneralSecurityException | IllegalArgumentException e) {
					dirty = true;
				}
			} else {
				dirty = true;
			}
		} else {
			dirty = true;
		}
		if (secrets.keyPair == null) {
			secrets.keyPair = IdentityCredential.generateKeyPair();
			dirty = true;
		}
		if (dirty) {
			secrets.save();
		}
		return secrets;
	}

	public boolean hasPassword() {
		return passwordHash != null && !passwordHash.isBlank();
	}

	public boolean verifyPassword(String candidate) {
		return hasPassword() && PasswordHasher.verify(candidate, passwordHash);
	}

	public synchronized void setPassword(String plainText) throws IOException {
		if (plainText == null || plainText.isEmpty()) {
			throw new IllegalArgumentException("password cannot be empty");
		}
		this.passwordHash = PasswordHasher.hash(plainText);
		save();
	}

	public synchronized void clearPassword() throws IOException {
		this.passwordHash = null;
		save();
	}

	public KeyPair keyPair() {
		return keyPair;
	}

	public String fingerprint() {
		return IdentityCredential.fingerprint(keyPair.getPublic());
	}

	private synchronized void save() throws IOException {
		Path parent = file.toAbsolutePath().getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Properties props = new Properties();
		if (passwordHash != null) {
			props.setProperty(KEY_PASSWORD, passwordHash);
		}
		props.setProperty(KEY_PUBLIC, IdentityCredential.encodePublicKey(keyPair.getPublic()));
		props.setProperty(KEY_PRIVATE, IdentityCredential.encodePrivateKey(keyPair.getPrivate()));
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		try (Writer writer = Files.newBufferedWriter(tmp)) {
			props.store(writer, "earthflax server secrets - do not share");
		}
		Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
	}
}
