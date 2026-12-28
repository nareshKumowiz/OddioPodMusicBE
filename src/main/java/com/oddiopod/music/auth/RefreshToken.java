package com.oddiopod.music.auth;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "refresh_tokens")
public class RefreshToken {

	@Id
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "token_hash", length = 64)
	private String tokenHash;

	/** Shared by all tokens that follow from one sign-in. */
	@Column(name = "session_id", nullable = false)
	private UUID sessionId;

	@Column(name = "user_id", nullable = false)
	private UUID userId;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "expires_at", nullable = false)
	private Instant expiresAt;

	/** When it was first exchanged for a new one. */
	@Column(name = "used_at")
	private Instant usedAt;

	@Column(name = "revoked_at")
	private Instant revokedAt;

	protected RefreshToken() {
	}

	public RefreshToken(String tokenHash, UUID sessionId, UUID userId, Instant createdAt, Instant expiresAt) {
		this.tokenHash = tokenHash;
		this.sessionId = sessionId;
		this.userId = userId;
		this.createdAt = createdAt;
		this.expiresAt = expiresAt;
	}

	void markUsed(Instant now) {
		if (this.usedAt == null) {
			this.usedAt = now;
		}
	}

	public UUID getSessionId() {
		return this.sessionId;
	}

	public UUID getUserId() {
		return this.userId;
	}

	public Instant getExpiresAt() {
		return this.expiresAt;
	}

	public Instant getUsedAt() {
		return this.usedAt;
	}

	public Instant getRevokedAt() {
		return this.revokedAt;
	}

}
