package com.oddiopod.music.auth;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;

/**
 * App sign-in settings, bound from {@code oddiopod.auth.*}.
 *
 * @param jwtSecretFile   file with the secret that signs our access tokens, at least 32 characters
 * @param refreshTokenTtl how long a refresh token is valid if it is not used
 * @param providers       how to check each provider's ID tokens
 */
@Validated
@ConfigurationProperties(prefix = "oddiopod.auth")
public record AuthProperties(
		@NotNull Path jwtSecretFile,
		@NotNull @DefaultValue("15m") Duration accessTokenTtl,
		@NotNull @DefaultValue("30d") Duration refreshTokenTtl,
		@DefaultValue Map<AuthProvider, @Valid Provider> providers) {

	/**
	 * @param issuers       accepted values of the token's {@code iss} claim
	 * @param jwksUri       where the provider publishes its public signing keys
	 * @param clientIds     our app's ids at this provider; the token's {@code aud} must be one of them.
	 *                      The provider is switched off while this is empty
	 * @param simulatorJwks <strong>development only</strong>: a file with an extra key to accept, so
	 *                      that scripts can sign in without the real provider
	 */
	public record Provider(@NotEmpty List<String> issuers, @NotNull String jwksUri, @DefaultValue List<String> clientIds,
			Path simulatorJwks) {

		public Provider {
			clientIds = clientIds.stream().map(String::trim).filter(StringUtils::hasText).toList();
		}

		public boolean enabled() {
			return !this.clientIds.isEmpty();
		}

	}

}
