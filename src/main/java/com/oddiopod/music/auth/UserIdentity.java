package com.oddiopod.music.auth;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Links a Google or Apple account to a user. */
@Entity
@Table(name = "user_identities")
public class UserIdentity {

	@Id
	private UUID id;

	@Column(name = "user_id", nullable = false)
	private UUID userId;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "auth_provider")
	private AuthProvider provider;

	/** The provider's permanent id for the person. */
	@Column(nullable = false)
	private String subject;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "last_login_at", nullable = false)
	private Instant lastLoginAt;

	protected UserIdentity() {
	}

	public UserIdentity(UUID userId, AuthProvider provider, String subject, Instant now) {
		this.id = UUID.randomUUID();
		this.userId = userId;
		this.provider = provider;
		this.subject = subject;
		this.createdAt = now;
		this.lastLoginAt = now;
	}

	public void loggedIn(Instant now) {
		this.lastLoginAt = now;
	}

	public UUID getUserId() {
		return this.userId;
	}

}
