package com.earthflax.common.security;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * PBKDF2-HMAC-SHA256 password hashing for server passwords. Only the hash is
 * ever written to disk; plain-text passwords never touch the secrets file.
 */
public final class PasswordHasher {

	private static final String SCHEME = "pbkdf2-sha256";
	private static final int ITERATIONS = 120_000;
	private static final int SALT_BYTES = 16;
	private static final int KEY_BITS = 256;

	private PasswordHasher() {
	}

	/** Hashes a password into a self-describing string: pbkdf2-sha256$iterations$salt$hash. */
	public static String hash(String password) {
		if (password == null) {
			throw new IllegalArgumentException("password is null");
		}
		byte[] salt = new byte[SALT_BYTES];
		new SecureRandom().nextBytes(salt);
		byte[] derived = derive(password, salt, ITERATIONS);
		Base64.Encoder b64 = Base64.getEncoder().withoutPadding();
		return SCHEME + "$" + ITERATIONS + "$" + b64.encodeToString(salt) + "$" + b64.encodeToString(derived);
	}

	/** Constant-time verification against a stored hash produced by {@link #hash(String)}. */
	public static boolean verify(String password, String stored) {
		if (password == null || stored == null) {
			return false;
		}
		String[] parts = stored.split("\\$");
		if (parts.length != 4 || !SCHEME.equals(parts[0])) {
			return false;
		}
		try {
			int iterations = Integer.parseInt(parts[1]);
			if (iterations < 1000 || iterations > 10_000_000) {
				return false;
			}
			byte[] salt = Base64.getDecoder().decode(parts[2]);
			byte[] expected = Base64.getDecoder().decode(parts[3]);
			byte[] actual = derive(password, salt, iterations);
			return MessageDigest.isEqual(expected, actual);
		} catch (RuntimeException e) {
			return false;
		}
	}

	private static byte[] derive(String password, byte[] salt, int iterations) {
		try {
			PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS);
			SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
			return factory.generateSecret(spec).getEncoded();
		} catch (Exception e) {
			throw new IllegalStateException("PBKDF2 is not available in this JVM", e);
		}
	}
}
