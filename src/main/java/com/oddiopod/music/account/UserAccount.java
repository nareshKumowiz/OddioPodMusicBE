package com.oddiopod.music.account;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.oddiopod.music.security.Roles;

/** A mobile app user, created at their first sign-in with Google or Apple. */
@Entity
@Table(name = "users")
public class UserAccount {

	@Id
	private UUID id;

	/** Lower case and verified by the sign-in provider, or null if the provider gave none. */
	@Column(unique = true)
	private String email;

	@Column(name = "display_name")
	private String displayName;

	/** One of {@link Roles}. */
	@Column(nullable = false)
	private String role;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected UserAccount() {
	}

	public UserAccount(String email, String displayName, Instant createdAt) {
		this.id = UUID.randomUUID();
		this.email = email;
		this.displayName = displayName;
		this.role = Roles.USER;
		this.createdAt = createdAt;
	}

	public UUID getId() {
		return this.id;
	}

	public String getEmail() {
		return this.email;
	}

	public String getDisplayName() {
		return this.displayName;
	}

	public String getRole() {
		return this.role;
	}

	public Instant getCreatedAt() {
		return this.createdAt;
	}

}
