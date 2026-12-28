package com.oddiopod.music.account;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.oddiopod.music.claim.ClaimTokenService;
import com.oddiopod.music.claim.IssuedClaimToken;
import com.oddiopod.music.device.Device;
import com.oddiopod.music.device.DeviceRepository;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The user always comes from the access token, never from the request. */
@RestController
@RequestMapping("/api/v1/users/me")
public class UserController {

	private final DeviceRepository devices;

	private final ClaimTokenService claimTokens;

	public UserController(DeviceRepository devices, ClaimTokenService claimTokens) {
		this.devices = devices;
		this.claimTokens = claimTokens;
	}

	@PostMapping("/claim-tokens")
	@ResponseStatus(HttpStatus.CREATED)
	public IssuedClaimToken newClaimToken(@AuthenticationPrincipal Jwt accessToken) {
		return this.claimTokens.issue(userId(accessToken));
	}

	@GetMapping("/devices")
	public List<DeviceSummary> devices(@AuthenticationPrincipal Jwt accessToken) {
		return this.devices.findActiveByUserId(userId(accessToken)).stream().map(DeviceSummary::of).toList();
	}

	private static UUID userId(Jwt accessToken) {
		return UUID.fromString(accessToken.getSubject());
	}

	public record DeviceSummary(String deviceId, String status, String certSerialNumber, String certThumbprint,
			Instant certExpiresAt, Instant provisionedAt, Instant lastSeenAt) {

		static DeviceSummary of(Device d) {
			return new DeviceSummary(d.getDeviceId(), d.getStatus().name(), d.getActiveCertSerial(),
					d.getActiveCertThumbprint(), d.getActiveCertExpiresAt(), d.getProvisionedAt(), d.getLastSeenAt());
		}

	}

}
