package com.oddiopod.music.claim;

import java.time.Duration;

import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Claim token settings, bound from {@code oddiopod.claim.*}.
 *
 * @param ttl how long a new claim token stays valid
 */
@Validated
@ConfigurationProperties(prefix = "oddiopod.claim")
public record ClaimProperties(@NotNull @DefaultValue("24h") Duration ttl) {
}
