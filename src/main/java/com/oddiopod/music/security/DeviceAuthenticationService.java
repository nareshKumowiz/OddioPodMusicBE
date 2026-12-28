package com.oddiopod.music.security;

import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.oddiopod.music.device.Device;
import com.oddiopod.music.device.DeviceRepository;
import com.oddiopod.music.device.DeviceStatus;
import com.oddiopod.music.pki.Certificates;
import com.oddiopod.music.pki.PkiProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.AuthenticationUserDetailsService;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.stereotype.Service;

/**
 * Decides the role of a client certificate that TLS has already verified against the device CA.
 * <ul>
 * <li>CN equal to the shared claim identity: {@code ROLE_PROVISION}.</li>
 * <li>Otherwise the CN must be a device in the database whose status is ACTIVE <em>and</em> whose
 * stored thumbprint equals the presented certificate's. It gets the role stored in
 * {@code devices.role}, normally {@code ROLE_DEVICE}. Matching the thumbprint, not just the CN, means
 * an old or revoked certificate for the same pod is refused.</li>
 * </ul>
 * Anything else is refused, and the request continues as anonymous (403 on protected paths).
 */
@Service
public class DeviceAuthenticationService implements AuthenticationUserDetailsService<PreAuthenticatedAuthenticationToken> {

	private static final Logger log = LoggerFactory.getLogger(DeviceAuthenticationService.class);

	/** last_seen_at is written at most this often per device. */
	private static final Duration LAST_SEEN_RESOLUTION = Duration.ofSeconds(60);

	private final DeviceRepository devices;

	private final String claimCommonName;

	public DeviceAuthenticationService(DeviceRepository devices, PkiProperties pki) {
		this.devices = devices;
		this.claimCommonName = pki.claimCommonName();
	}

	@Override
	public UserDetails loadUserDetails(PreAuthenticatedAuthenticationToken token) {
		String cn = String.valueOf(token.getPrincipal());
		if (this.claimCommonName.equals(cn)) {
			return user(cn, Roles.PROVISION);
		}
		if (!(token.getCredentials() instanceof X509Certificate certificate)) {
			throw new UsernameNotFoundException("No client certificate");
		}
		Device device = this.devices.findById(cn).orElseThrow(() -> {
			log.warn("Refused certificate for unknown device {}", cn);
			return new UsernameNotFoundException("Unknown device");
		});
		if (device.getStatus() != DeviceStatus.ACTIVE) {
			log.warn("Refused device {}: status {}", cn, device.getStatus());
			throw new UsernameNotFoundException("Device is not active");
		}
		if (!Certificates.thumbprint(certificate).equals(device.getActiveCertThumbprint())) {
			log.warn("Refused device {}: certificate is not the one on record", cn);
			throw new UsernameNotFoundException("Certificate is not the current one for this device");
		}
		Instant now = Instant.now();
		this.devices.touchLastSeen(cn, now, now.minus(LAST_SEEN_RESOLUTION));
		return user(cn, device.getRole());
	}

	private static UserDetails user(String name, String role) {
		return new User(name, "", List.of(new SimpleGrantedAuthority("ROLE_" + role)));
	}

}
