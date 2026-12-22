package com.oddiopod.music.pki;

import java.nio.file.Path;
import java.time.Duration;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Device certificate authority settings, bound from {@code oddiopod.pki.*}.
 *
 * @param intermediateCert   PEM certificate of the intermediate CA that signs device certificates
 * @param intermediateKey    PEM private key of that intermediate CA (dev only; production uses KMS)
 * @param rootCert           PEM certificate of the root CA, returned to pods as part of the chain
 * @param deviceCertValidity how long a newly issued device certificate is valid
 * @param claimCommonName    CN of the shared claim certificate baked into the firmware
 */
@Validated
@ConfigurationProperties(prefix = "oddiopod.pki")
public record PkiProperties(
		@NotNull Path intermediateCert,
		@NotNull Path intermediateKey,
		@NotNull Path rootCert,
		@NotNull @DefaultValue("365d") Duration deviceCertValidity,
		@NotBlank @DefaultValue("fleet-claim-cert") String claimCommonName) {
}
