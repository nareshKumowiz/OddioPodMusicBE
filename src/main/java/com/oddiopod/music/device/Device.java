package com.oddiopod.music.device;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A pod's permanent identity. {@code deviceId} equals the CN of its client certificate. */
@Entity
@Table(name = "devices")
public class Device {

	@Id
	@Column(name = "device_id")
	private String deviceId;

	@Column(name = "owner_user_id")
	private String ownerUserId;

	@Column(name = "cert_serial_number", unique = true)
	private String certSerialNumber;

	@Column(name = "cert_thumbprint")
	private String certThumbprint;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(nullable = false)
	private DeviceStatus status;

	@Column(name = "cert_expires_at")
	private Instant certExpiresAt;

	@Column(name = "provisioned_at")
	private Instant provisionedAt;

	@Column(name = "last_seen_at")
	private Instant lastSeenAt;

	protected Device() {
	}

	public Device(String deviceId) {
		this.deviceId = deviceId;
		this.status = DeviceStatus.UNBOUND;
	}

	/** Binds the device to its owner and its newly issued certificate, and makes it ACTIVE. */
	public void provision(String ownerUserId, String certSerialNumber, String certThumbprint, Instant certExpiresAt,
			Instant now) {
		this.ownerUserId = ownerUserId;
		this.certSerialNumber = certSerialNumber;
		this.certThumbprint = certThumbprint;
		this.certExpiresAt = certExpiresAt;
		this.provisionedAt = now;
		this.lastSeenAt = null;
		this.status = DeviceStatus.ACTIVE;
	}

	public String getDeviceId() {
		return this.deviceId;
	}

	public String getOwnerUserId() {
		return this.ownerUserId;
	}

	public String getCertSerialNumber() {
		return this.certSerialNumber;
	}

	public String getCertThumbprint() {
		return this.certThumbprint;
	}

	public DeviceStatus getStatus() {
		return this.status;
	}

	public void setStatus(DeviceStatus status) {
		this.status = status;
	}

	public Instant getCertExpiresAt() {
		return this.certExpiresAt;
	}

	public Instant getProvisionedAt() {
		return this.provisionedAt;
	}

	public Instant getLastSeenAt() {
		return this.lastSeenAt;
	}

}
