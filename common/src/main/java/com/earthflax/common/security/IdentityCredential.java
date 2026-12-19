package com.earthflax.common.security;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

/**
 * Optional signed identity credentials.
 *
 * <p>The accountless Player ID file is not cryptographic proof of identity:
 * anyone holding a copy can use it. Servers that need stronger verification
 * can mark a Player ID as trusted and issue an Ed25519-signed credential
 * bound to that Player ID and server key. The client presents the credential
 * on later joins; the server verifies it with its own public key.
 *
 * <p>Token format: {@code efxc1.<base64url(claims json)>.<base64url(signature)>}.
 * The signature covers {@code "efxc1." + base64url(claims)}.
 */
public final class IdentityCredential {

	public static final String PREFIX = "efxc1";
	private static final Gson GSON = new Gson();
	private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
	private static final Base64.Decoder B64D = Base64.getUrlDecoder();

	private IdentityCredential() {
	}

	public record Claims(String server, String playerId, String username, long issuedAtMs, long expiresAtMs) {
	}

	/** Thrown when a credential is malformed, forged, expired or issued by another server. */
	public static final class InvalidCredentialException extends Exception {
		public InvalidCredentialException(String message) {
			super(message);
		}
	}

	public static KeyPair generateKeyPair() {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("Ed25519");
			return generator.generateKeyPair();
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("Ed25519 is not available in this JVM", e);
		}
	}

	/** SHA-256 fingerprint of the server public key, first 16 bytes as lowercase hex. */
	public static String fingerprint(PublicKey key) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getEncoded());
			StringBuilder sb = new StringBuilder(32);
			for (int i = 0; i < 16; i++) {
				sb.append(String.format("%02x", digest[i]));
			}
			return sb.toString();
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	/** Issues a credential for a trusted player on the server owning {@code keyPair}. */
	public static String issue(KeyPair keyPair, UUID playerId, String username, Instant issuedAt, Duration validity) {
		String server = fingerprint(keyPair.getPublic());
		long now = issuedAt.toEpochMilli();
		Claims claims = new Claims(server, playerId.toString(), username, now, now + validity.toMillis());
		String payload = B64.encodeToString(GSON.toJson(claims).getBytes(StandardCharsets.UTF_8));
		String signingInput = PREFIX + "." + payload;
		try {
			Signature signer = Signature.getInstance("Ed25519");
			signer.initSign(keyPair.getPrivate());
			signer.update(signingInput.getBytes(StandardCharsets.US_ASCII));
			String signature = B64.encodeToString(signer.sign());
			return signingInput + "." + signature;
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("failed to sign credential", e);
		}
	}

	/** Verifies a token against the server's public key and returns its claims. */
	public static Claims verify(PublicKey serverKey, String token, Instant now)
		throws InvalidCredentialException {
		if (token == null || token.isBlank()) {
			throw new InvalidCredentialException("empty credential");
		}
		String[] parts = token.split("\\.");
		if (parts.length != 3 || !PREFIX.equals(parts[0])) {
			throw new InvalidCredentialException("unrecognised credential format");
		}
		try {
			byte[] sig = B64D.decode(parts[2]);
			Signature verifier = Signature.getInstance("Ed25519");
			verifier.initVerify(serverKey);
			verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
			if (!verifier.verify(sig)) {
				throw new InvalidCredentialException("credential signature is not valid");
			}
			Claims claims;
			try {
				claims = GSON.fromJson(new String(B64D.decode(parts[1]), StandardCharsets.UTF_8), Claims.class);
			} catch (JsonParseException | IllegalArgumentException e) {
				throw new InvalidCredentialException("credential payload is malformed");
			}
			if (claims == null || claims.server == null || claims.playerId == null) {
				throw new InvalidCredentialException("credential payload is incomplete");
			}
			if (!claims.server.equals(fingerprint(serverKey))) {
				throw new InvalidCredentialException("credential was issued by a different server");
			}
			if (claims.expiresAtMs > 0 && now.toEpochMilli() > claims.expiresAtMs) {
				throw new InvalidCredentialException("credential has expired");
			}
			UUID.fromString(claims.playerId);
			return claims;
		} catch (InvalidCredentialException e) {
			throw e;
		} catch (GeneralSecurityException | IllegalArgumentException e) {
			throw new InvalidCredentialException("credential is malformed: " + e.getMessage());
		}
	}

	/** Decodes the claims without verifying the signature (for display only). */
	public static Claims peek(String token) {
		try {
			String[] parts = token.split("\\.");
			if (parts.length != 3 || !PREFIX.equals(parts[0])) {
				return null;
			}
			return GSON.fromJson(new String(B64D.decode(parts[1]), StandardCharsets.UTF_8), Claims.class);
		} catch (RuntimeException e) {
			return null;
		}
	}

	public static String encodePublicKey(PublicKey key) {
		return Base64.getEncoder().encodeToString(key.getEncoded());
	}

	public static PublicKey decodePublicKey(String encoded) throws GeneralSecurityException {
		byte[] bytes = Base64.getDecoder().decode(encoded);
		return KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(bytes));
	}

	public static String encodePrivateKey(PrivateKey key) {
		return Base64.getEncoder().encodeToString(key.getEncoded());
	}

	public static PrivateKey decodePrivateKey(String encoded) throws GeneralSecurityException {
		byte[] bytes = Base64.getDecoder().decode(encoded);
		return KeyFactory.getInstance("Ed25519").generatePrivate(new java.security.spec.PKCS8EncodedKeySpec(bytes));
	}
}
