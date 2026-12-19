package com.earthflax.common.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.security.KeyPair;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SecurityTest {

	@Test
	void passwordHashesAreSaltedAndVerifiable() {
		String a = PasswordHasher.hash("hunter2");
		String b = PasswordHasher.hash("hunter2");
		assertNotEquals(a, b, "random salt makes each hash unique");
		assertTrue(a.startsWith("pbkdf2-sha256$"));
		assertFalse(a.contains("hunter2"));
		assertTrue(PasswordHasher.verify("hunter2", a));
		assertTrue(PasswordHasher.verify("hunter2", b));
		assertFalse(PasswordHasher.verify("hunter3", a));
		assertFalse(PasswordHasher.verify("", a));
		assertFalse(PasswordHasher.verify("hunter2", "garbage"));
		assertFalse(PasswordHasher.verify("hunter2", null));
	}

	@Test
	void signedCredentialsVerifyAndRejectTampering() throws Exception {
		KeyPair keys = IdentityCredential.generateKeyPair();
		UUID player = UUID.randomUUID();
		Instant now = Instant.parse("2026-05-01T10:00:00Z");
		String token = IdentityCredential.issue(keys, player, "Alex", now, Duration.ofDays(30));

		IdentityCredential.Claims claims = IdentityCredential.verify(keys.getPublic(), token, now.plus(Duration.ofDays(1)));
		assertEquals(player.toString(), claims.playerId());
		assertEquals("Alex", claims.username());
		assertEquals(IdentityCredential.fingerprint(keys.getPublic()), claims.server());

		// Tampered payload
		String[] parts = token.split("\\.");
		String forgedPayload = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
			("{\"server\":\"" + claims.server() + "\",\"playerId\":\"" + UUID.randomUUID()
				+ "\",\"username\":\"Mallory\",\"issuedAtMs\":0,\"expiresAtMs\":0}").getBytes());
		String forged = parts[0] + "." + forgedPayload + "." + parts[2];
		assertThrows(IdentityCredential.InvalidCredentialException.class,
			() -> IdentityCredential.verify(keys.getPublic(), forged, now));

		// Expired
		assertThrows(IdentityCredential.InvalidCredentialException.class,
			() -> IdentityCredential.verify(keys.getPublic(), token, now.plus(Duration.ofDays(31))));

		// Different server key
		KeyPair other = IdentityCredential.generateKeyPair();
		assertThrows(IdentityCredential.InvalidCredentialException.class,
			() -> IdentityCredential.verify(other.getPublic(), token, now));

		assertThrows(IdentityCredential.InvalidCredentialException.class,
			() -> IdentityCredential.verify(keys.getPublic(), "garbage", now));
		assertThrows(IdentityCredential.InvalidCredentialException.class,
			() -> IdentityCredential.verify(keys.getPublic(), "efxc1.a.b", now));
	}

	@Test
	void credentialStoreRoundTrip(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("credentials.json");
		CredentialStore store = new CredentialStore(file);
		store.put("abc123", "efxc1.x.y", "Test Server");
		store.save();

		CredentialStore reloaded = new CredentialStore(file).load();
		assertEquals("efxc1.x.y", reloaded.tokenFor("abc123"));
		assertNull(reloaded.tokenFor("missing"));
		assertEquals("abc123", CredentialStore.fingerprintOf("efxc1." + java.util.Base64.getUrlEncoder()
			.withoutPadding().encodeToString("{\"server\":\"abc123\",\"playerId\":\"p\"}".getBytes()) + ".sig"));
	}
}
