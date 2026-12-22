package com.oddiopod.music.device;

import com.oddiopod.music.device.ProvisioningService.ProvisionResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code POST /api/v1/devices/provision}. Reachable only over mTLS with the shared claim
 * certificate ({@code ROLE_PROVISION}); see the security configuration.
 */
@RestController
public class ProvisioningController {

	private final ProvisioningService provisioning;

	public ProvisioningController(ProvisioningService provisioning) {
		this.provisioning = provisioning;
	}

	@PostMapping("/api/v1/devices/provision")
	@ResponseStatus(HttpStatus.CREATED)
	public ProvisionResult provision(@Valid @RequestBody ProvisionRequest request) {
		return this.provisioning.provision(request.csrPem(), request.claimToken());
	}

	public record ProvisionRequest(@NotBlank @Size(max = 8192) String csrPem,
			@NotBlank @Size(max = 256) String claimToken) {
	}

}
