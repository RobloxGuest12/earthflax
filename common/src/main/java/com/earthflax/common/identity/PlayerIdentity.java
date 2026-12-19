package com.earthflax.common.identity;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A persistent, accountless earthflax player identity.
 *
 * <p>The UUID is generated once at first launch and is the stable identity
 * across username changes, machines and worlds. The username is local data:
 * it is unique within a server (or public directory), not globally, and it
 * can be renamed without affecting the Player ID.
 */
public final class PlayerIdentity {

	private final UUID playerId;
	private String username;
	private String displayName;
	private final AvatarConfig avatar;
	private final Instant createdAt;
	private String note;

	private PlayerIdentity(Builder b) {
		this.playerId = b.playerId;
		this.username = b.username;
		this.displayName = b.displayName;
		this.avatar = b.avatar;
		this.createdAt = b.createdAt;
		this.note = b.note;
	}

	/** Creates a brand-new identity with a random UUID v4. */
	public static PlayerIdentity newIdentity(String username, Instant createdAt) {
		Objects.requireNonNull(createdAt, "createdAt");
		return builder()
			.playerId(UUID.randomUUID())
			.username(username)
			.displayName(username)
			.avatar(new AvatarConfig())
			.createdAt(createdAt)
			.build();
	}

	public static Builder builder() {
		return new Builder();
	}

	public UUID playerId() {
		return playerId;
	}

	public String username() {
		return username;
	}

	public AvatarConfig avatar() {
		return avatar;
	}

	public Instant createdAt() {
		return createdAt;
	}

	public String displayName() {
		if (displayName == null || displayName.isBlank()) {
			return username;
		}
		return displayName;
	}

	public String note() {
		return note;
	}

	/** Sets the display name, or clears it when null/blank. */
	public void setDisplayName(String displayName) {
		this.displayName = displayName == null || displayName.isBlank() ? null : displayName.trim();
	}

	public void setUsername(String username) {
		this.username = Objects.requireNonNull(username, "username");
	}

	/**
	 * Returns this identity with a new username. The Player ID is unchanged,
	 * as the accountless design requires.
	 */
	public PlayerIdentity withUsername(String newUsername) {
		return builder()
			.playerId(playerId)
			.username(newUsername)
			.displayName(displayName)
			.avatar(avatar.copy())
			.createdAt(createdAt)
			.note(note)
			.build();
	}

	/** Returns a copy with the given display name (null/blank clears it). */
	public PlayerIdentity withDisplayName(String newDisplayName) {
		return builder()
			.playerId(playerId)
			.username(username)
			.displayName(newDisplayName)
			.avatar(avatar.copy())
			.createdAt(createdAt)
			.note(note)
			.build();
	}

	/** Returns a copy with a sanitized copy of the given avatar. */
	public PlayerIdentity withAvatar(AvatarConfig newAvatar) {
		return builder()
			.playerId(playerId)
			.username(username)
			.displayName(displayName)
			.avatar(newAvatar == null ? new AvatarConfig() : newAvatar.sanitized())
			.createdAt(createdAt)
			.note(note)
			.build();
	}

	@Override
	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (!(o instanceof PlayerIdentity other)) {
			return false;
		}
		return playerId.equals(other.playerId);
	}

	@Override
	public int hashCode() {
		return Objects.hash(playerId);
	}

	@Override
	public String toString() {
		return "PlayerIdentity[" + playerId + " as " + username + "]";
	}

	public static final class Builder {
		private UUID playerId;
		private String username;
		private String displayName;
		private AvatarConfig avatar = new AvatarConfig();
		private Instant createdAt;
		private String note;

		public Builder playerId(UUID playerId) {
			this.playerId = playerId;
			return this;
		}

		public Builder username(String username) {
			this.username = username;
			return this;
		}

		public Builder displayName(String displayName) {
			this.displayName = displayName;
			return this;
		}

		public Builder avatar(AvatarConfig avatar) {
			this.avatar = avatar == null ? new AvatarConfig() : avatar;
			return this;
		}

		public Builder createdAt(Instant createdAt) {
			this.createdAt = createdAt;
			return this;
		}

		public Builder note(String note) {
			this.note = note;
			return this;
		}

		public PlayerIdentity build() {
			Objects.requireNonNull(playerId, "playerId");
			Objects.requireNonNull(username, "username");
			Objects.requireNonNull(createdAt, "createdAt");
			return new PlayerIdentity(this);
		}
	}
}
