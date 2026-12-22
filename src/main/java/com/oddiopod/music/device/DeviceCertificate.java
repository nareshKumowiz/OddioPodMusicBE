package com.oddiopod.music.device;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One certificate issued to a pod. Rows are kept as history; at most one per pod is current. */
@Entity
@Table(name = "device_certificates")
public class DeviceCertificate {

	@Id
	@GeneratedValue
	private UUID id;

	@Column(name = "device_id", nullable = false)
	private String deviceId;

	@Column(name = "serial_number", nullable = false, unique = true)
	private String serialNumber;

	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "thumbprint_sha256", nullable = false, unique = true, length = 64)
	private String thumbprintSha256;

	@Column(name = "issued_at", nullable = false)
	private Instant issuedAt;

	@Column(name = "expires_at", nullable = false)
	private Instant expiresAt;

	@Column(name = "revoked_at")
	private Instant revokedAt;

	@Column(name = "revocation_reason")
	private String revocationReason;

	@Column(name = "is_current", nullable = false)
	private boolean current;

	protected DeviceCertificate() {
	}

	public DeviceCertificate(String deviceId, String serialNumber, String thumbprintSha256, Instant issuedAt,
			Instant expiresAt) {
		this.deviceId = deviceId;
		this.serialNumber = serialNumber;
		this.thumbprintSha256 = thumbprintSha256;
		this.issuedAt = issuedAt;
		this.expiresAt = expiresAt;
		this.current = true;
	}

	public String getDeviceId() {
		return this.deviceId;
	}

	public String getSerialNumber() {
		return this.serialNumber;
	}

	public String getThumbprintSha256() {
		return this.thumbprintSha256;
	}

	public Instant getIssuedAt() {
		return this.issuedAt;
	}

	public Instant getExpiresAt() {
		return this.expiresAt;
	}

	public Instant getRevokedAt() {
		return this.revokedAt;
	}

	public String getRevocationReason() {
		return this.revocationReason;
	}

	public boolean isCurrent() {
		return this.current;
	}

}
