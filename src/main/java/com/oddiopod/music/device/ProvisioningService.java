package com.oddiopod.music.device;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import com.oddiopod.music.claim.ClaimToken;
import com.oddiopod.music.claim.ClaimTokenService;
import com.oddiopod.music.pki.CertificateAuthority;
import com.oddiopod.music.pki.Certificates;
import com.oddiopod.music.pki.DeviceCsr;
import com.oddiopod.music.pki.IssuedCertificate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Phase 2 of onboarding: a pod trades a claim token and a CSR for its permanent certificate
 * (design doc section 7.2).
 */
@Service
public class ProvisioningService {

	private static final Logger log = LoggerFactory.getLogger(ProvisioningService.class);

	private final ClaimTokenService claimTokens;

	private final DeviceRepository devices;

	private final DeviceCertificateRepository certificates;

	private final UserDeviceRepository userDevices;

	private final CertificateAuthority ca;

	public ProvisioningService(ClaimTokenService claimTokens, DeviceRepository devices,
			DeviceCertificateRepository certificates, UserDeviceRepository userDevices, CertificateAuthority ca) {
		this.claimTokens = claimTokens;
		this.devices = devices;
		this.certificates = certificates;
		this.userDevices = userDevices;
		this.ca = ca;
	}

	/**
	 * Checks the token and CSR, signs the certificate, stores the device as ACTIVE, adds the
	 * certificate to its history, binds it to the token's user and consumes the token, all in one
	 * transaction: if any step fails, nothing is saved and the token stays usable.
	 */
	@Transactional
	public ProvisionResult provision(String csrPem, String rawClaimToken) {
		ClaimToken token = this.claimTokens.check(rawClaimToken);
		DeviceCsr csr = DeviceCsr.parse(csrPem);

		Device device = this.devices.findById(csr.deviceId()).orElseGet(() -> new Device(csr.deviceId()));
		if (device.getStatus() == DeviceStatus.ACTIVE || device.getStatus() == DeviceStatus.REVOKED) {
			// ACTIVE: already owned. REVOKED: blocked for good.
			throw new DeviceAlreadyRegisteredException(csr.deviceId(), device.getStatus());
		}

		Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
		// Close what an unbound pod still has open from its previous owner.
		this.userDevices.unbindDevice(csr.deviceId(), now);
		this.certificates.retireCurrent(csr.deviceId(), now, "REPROVISIONED");
		if (this.userDevices.existsByUserIdAndUnboundAtIsNull(token.getUserId())) {
			throw new UserAlreadyHasDeviceException();
		}

		IssuedCertificate issued = this.ca.issueDeviceCertificate(csr.deviceId(), csr.publicKey());
		Instant expiresAt = issued.certificate().getNotAfter().toInstant();
		device.provision(issued.serialNumberHex(), issued.thumbprint(), expiresAt, now);
		this.devices.saveAndFlush(device);
		this.certificates.save(new DeviceCertificate(csr.deviceId(), issued.serialNumberHex(), issued.thumbprint(), now,
				expiresAt));
		this.userDevices.save(new UserDevice(token.getUserId(), csr.deviceId(), now));
		this.claimTokens.consume(rawClaimToken, csr.deviceId());

		log.info("Provisioned {} for user {} (cert serial {}, expires {})", csr.deviceId(), token.getUserId(),
				issued.serialNumberHex(), expiresAt);
		return new ProvisionResult(csr.deviceId(), Certificates.toPem(issued.certificate()),
				Certificates.toPem(this.ca.issuerChain()), issued.serialNumberHex(), issued.thumbprint(), expiresAt);
	}

	/**
	 * What the pod stores in {@code certs_nvs}.
	 *
	 * @param deviceId            the pod's id, equal to the certificate CN
	 * @param certificatePem      the pod's permanent client certificate
	 * @param issuerChainPem      intermediate CA then root CA, for presenting a full chain
	 * @param certSerialNumber    serial number, lower-case hex
	 * @param certThumbprint      SHA-256 of the certificate DER, lower-case hex
	 * @param certExpiresAt       when the certificate must be renewed
	 */
	public record ProvisionResult(String deviceId, String certificatePem, String issuerChainPem,
			String certSerialNumber, String certThumbprint, Instant certExpiresAt) {
	}

}
