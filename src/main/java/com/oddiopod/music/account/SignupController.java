package com.oddiopod.music.account;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.oddiopod.music.claim.ClaimTokenService;
import com.oddiopod.music.claim.IssuedClaimToken;
import com.oddiopod.music.device.Device;
import com.oddiopod.music.device.DeviceRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Phase 1 of onboarding, as the mobile app would use it (design doc section 8, steps 1 to 3).
 * <p>
 * <strong>Dummy, for testing only.</strong> There is no password or JWT: anyone who knows a user
 * id can act as that user. Turn these endpoints off with {@code oddiopod.dev-api.enabled=false}
 * once real login exists.
 */
@RestController
@ConditionalOnBooleanProperty(name = "oddiopod.dev-api.enabled", matchIfMissing = true)
public class SignupController {

	private final UserAccountRepository users;

	private final DeviceRepository devices;

	private final ClaimTokenService claimTokens;

	public SignupController(UserAccountRepository users, DeviceRepository devices, ClaimTokenService claimTokens) {
		this.users = users;
		this.devices = devices;
		this.claimTokens = claimTokens;
	}

	/** Creates a user and returns their first claim token, to hand to a pod over BLE. */
	@PostMapping("/api/v1/auth/signup")
	@ResponseStatus(HttpStatus.CREATED)
	@Transactional
	public SignupResponse signup(@Valid @RequestBody SignupRequest request) {
		String email = request.email().trim().toLowerCase(Locale.ROOT);
		if (this.users.existsByEmailIgnoreCase(email)) {
			throw new EmailAlreadyRegisteredException(email);
		}
		UserAccount user = this.users.saveAndFlush(
				new UserAccount(email, request.name(), Instant.now().truncatedTo(ChronoUnit.MICROS)));
		IssuedClaimToken token = this.claimTokens.issue(user.getId());
		return new SignupResponse(user.getId(), user.getEmail(), token.claimToken(), token.expiresAt());
	}

	/** A fresh claim token for an existing user, for example after the first one expired. */
	@PostMapping("/api/v1/users/{userId}/claim-tokens")
	@ResponseStatus(HttpStatus.CREATED)
	public IssuedClaimToken newClaimToken(@PathVariable UUID userId) {
		return this.claimTokens.issue(userId);
	}

	/** The user's pods, to check that provisioning worked. */
	@GetMapping("/api/v1/users/{userId}/devices")
	public List<DeviceSummary> devices(@PathVariable UUID userId) {
		if (!this.users.existsById(userId)) {
			throw new UserNotFoundException(userId);
		}
		return this.devices.findActiveByUserId(userId)
			.stream()
			.map(DeviceSummary::of)
			.toList();
	}

	public record SignupRequest(@NotBlank @Email @Size(max = 255) String email, @Size(max = 120) String name) {
	}

	public record SignupResponse(UUID userId, String email, String claimToken, Instant claimTokenExpiresAt) {
	}

	public record DeviceSummary(String deviceId, String status, String certSerialNumber, String certThumbprint,
			Instant certExpiresAt, Instant provisionedAt, Instant lastSeenAt) {

		static DeviceSummary of(Device d) {
			return new DeviceSummary(d.getDeviceId(), d.getStatus().name(), d.getActiveCertSerial(),
					d.getActiveCertThumbprint(), d.getActiveCertExpiresAt(), d.getProvisionedAt(), d.getLastSeenAt());
		}

	}

}
