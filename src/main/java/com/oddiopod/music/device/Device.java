package com.oddiopod.music.device;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.oddiopod.music.security.Roles;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A pod's permanent identity. {@code deviceId} equals the CN of its client certificate. */
@Entity
@Table(name = "devices")
public class Device {

	@Id
	@Column(name = "device_id")
	private String deviceId;

	@Column(name = "active_cert_serial", unique = true)
	private String activeCertSerial;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "active_cert_thumbprint", length = 64)
	private String activeCertThumbprint;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "device_status")
	private DeviceStatus status;

	/** One of {@link Roles}: what the pod may do once its certificate is accepted. */
	@Column(nullable = false)
	private String role;

	@Column(name = "active_cert_expires_at")
	private Instant activeCertExpiresAt;

	@Column(name = "provisioned_at")
	private Instant provisionedAt;

	@Column(name = "last_seen_at")
	private Instant lastSeenAt;

	protected Device() {
	}

	public Device(String deviceId) {
		this.deviceId = deviceId;
		this.status = DeviceStatus.UNPROVISIONED;
		this.role = Roles.DEVICE;
	}

	/** Records the newly issued certificate and makes the device ACTIVE. */
	public void provision(String certSerial, String certThumbprint, Instant certExpiresAt, Instant now) {
		this.activeCertSerial = certSerial;
		this.activeCertThumbprint = certThumbprint;
		this.activeCertExpiresAt = certExpiresAt;
		this.provisionedAt = now;
		this.lastSeenAt = null;
		this.status = DeviceStatus.ACTIVE;
	}

	public String getDeviceId() {
		return this.deviceId;
	}

	public String getActiveCertSerial() {
		return this.activeCertSerial;
	}

	public String getActiveCertThumbprint() {
		return this.activeCertThumbprint;
	}

	public DeviceStatus getStatus() {
		return this.status;
	}

	public void setStatus(DeviceStatus status) {
		this.status = status;
	}

	public String getRole() {
		return this.role;
	}

	public Instant getActiveCertExpiresAt() {
		return this.activeCertExpiresAt;
	}

	public Instant getProvisionedAt() {
		return this.provisionedAt;
	}

	public Instant getLastSeenAt() {
		return this.lastSeenAt;
	}

}
