package com.oddiopod.music.device;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Binds a pod to a user. Active while {@code unboundAt} is null; past bindings are kept. */
@Entity
@Table(name = "user_devices")
public class UserDevice {

	@Id
	@GeneratedValue
	private UUID id;

	@Column(name = "user_id", nullable = false)
	private UUID userId;

	@Column(name = "device_id", nullable = false)
	private String deviceId;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "user_device_role")
	private UserDeviceRole role;

	@Column(name = "bound_at", nullable = false)
	private Instant boundAt;

	@Column(name = "unbound_at")
	private Instant unboundAt;

	protected UserDevice() {
	}

	public UserDevice(UUID userId, String deviceId, Instant boundAt) {
		this.userId = userId;
		this.deviceId = deviceId;
		this.role = UserDeviceRole.OWNER;
		this.boundAt = boundAt;
	}

	public UUID getUserId() {
		return this.userId;
	}

	public String getDeviceId() {
		return this.deviceId;
	}

	public UserDeviceRole getRole() {
		return this.role;
	}

	public Instant getBoundAt() {
		return this.boundAt;
	}

	public Instant getUnboundAt() {
		return this.unboundAt;
	}

}
