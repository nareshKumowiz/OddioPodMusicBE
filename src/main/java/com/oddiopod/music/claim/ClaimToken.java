package com.oddiopod.music.claim;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A one-time claim token. Only the SHA-256 hash of the token is stored. */
@Entity
@Table(name = "claim_tokens")
public class ClaimToken {

	@Id
	@Column(name = "token_hash")
	private String tokenHash;

	@Column(name = "user_id", nullable = false)
	private String userId;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(nullable = false)
	private ClaimTokenStatus status;

	@Column(name = "expires_at", nullable = false)
	private Instant expiresAt;

	@Column(name = "used_by_device_id")
	private String usedByDeviceId;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "consumed_at")
	private Instant consumedAt;

	protected ClaimToken() {
	}

	public ClaimToken(String tokenHash, String userId, Instant createdAt, Instant expiresAt) {
		this.tokenHash = tokenHash;
		this.userId = userId;
		this.status = ClaimTokenStatus.UNUSED;
		this.createdAt = createdAt;
		this.expiresAt = expiresAt;
	}

	public String getTokenHash() {
		return this.tokenHash;
	}

	public String getUserId() {
		return this.userId;
	}

	public ClaimTokenStatus getStatus() {
		return this.status;
	}

	public Instant getExpiresAt() {
		return this.expiresAt;
	}

	public String getUsedByDeviceId() {
		return this.usedByDeviceId;
	}

	public Instant getCreatedAt() {
		return this.createdAt;
	}

	public Instant getConsumedAt() {
		return this.consumedAt;
	}

}
