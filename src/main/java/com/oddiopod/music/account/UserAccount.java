package com.oddiopod.music.account;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A buyer account. Dummy for now: no password, created by the dev sign-up endpoint. */
@Entity
@Table(name = "users")
public class UserAccount {

	@Id
	private String id;

	@Column(nullable = false, unique = true)
	private String email;

	@Column(name = "display_name")
	private String displayName;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected UserAccount() {
	}

	public UserAccount(String email, String displayName, Instant createdAt) {
		this.id = UUID.randomUUID().toString();
		this.email = email;
		this.displayName = displayName;
		this.createdAt = createdAt;
	}

	public String getId() {
		return this.id;
	}

	public String getEmail() {
		return this.email;
	}

	public String getDisplayName() {
		return this.displayName;
	}

	public Instant getCreatedAt() {
		return this.createdAt;
	}

}
