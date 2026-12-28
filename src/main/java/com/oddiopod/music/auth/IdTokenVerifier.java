package com.oddiopod.music.auth;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.ParseException;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.JWKSourceBuilder;
import com.nimbusds.jose.jwk.source.RateLimitReachedException;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.DefaultResourceRetriever;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.core.NestedExceptionUtils;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Checks the ID token that the app received from the Google or Apple SDK: signed by the
 * provider, issued for our app, and not expired. Both use the same kind of token (OpenID
 * Connect), so they differ only in settings.
 */
@Component
public class IdTokenVerifier {

	private static final Logger log = LoggerFactory.getLogger(IdTokenVerifier.class);

	private static final int KEY_DOWNLOAD_TIMEOUT_MILLIS = 5000;

	private static final int KEY_DOWNLOAD_MAX_BYTES = 100 * 1024;

	private final Map<AuthProvider, JwtDecoder> decoders = new EnumMap<>(AuthProvider.class);

	public IdTokenVerifier(AuthProperties properties) {
		properties.providers().forEach((name, provider) -> {
			if (provider.enabled()) {
				this.decoders.put(name, decoder(name, provider));
			}
		});
		if (this.decoders.isEmpty()) {
			log.warn("No sign-in provider is set up, so nobody can sign in. Set GOOGLE_CLIENT_IDS, "
					+ "or use the 'dev' profile with scripts/simulate-app.sh.");
		}
		else {
			log.info("Sign-in is available with {}", this.decoders.keySet());
		}
	}

	/** @throws SignInException if the token is not valid or cannot be checked */
	public SocialProfile verify(AuthProvider provider, String idToken) {
		JwtDecoder decoder = this.decoders.get(provider);
		if (decoder == null) {
			throw SignInException.providerNotEnabled(provider);
		}
		try {
			return profile(provider, decoder.decode(idToken));
		}
		catch (BadJwtException ex) {
			log.warn("Refused {} ID token: {}", provider, ex.getMessage());
			throw SignInException.invalidIdToken(provider, ex);
		}
		catch (JwtException ex) {
			if (NestedExceptionUtils.getRootCause(ex) instanceof RateLimitReachedException) {
				// The keys were loaded moments ago and this token's key is not among them.
				log.warn("Refused {} ID token: unknown signing key", provider);
				throw SignInException.invalidIdToken(provider, ex);
			}
			log.error("Cannot load the signing keys of {}: {}", provider,
					NestedExceptionUtils.getMostSpecificCause(ex).toString());
			throw SignInException.providerUnavailable(provider, ex);
		}
	}

	private static SocialProfile profile(AuthProvider provider, Jwt token) {
		String email = token.getClaimAsString("email");
		// Apple sends "true" as a string. An unverified email could belong to someone else.
		boolean verified = "true".equals(String.valueOf(token.getClaims().get("email_verified")));
		if (!verified || !StringUtils.hasText(email) || email.length() > 255) {
			email = null;
		}
		return new SocialProfile(provider, token.getSubject(),
				email == null ? null : email.trim().toLowerCase(Locale.ROOT), token.getClaimAsString("name"));
	}

	private static JwtDecoder decoder(AuthProvider name, AuthProperties.Provider provider) {
		DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
		processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, keys(name, provider)));
		// Claims are checked by the validators below instead.
		processor.setJWTClaimsSetVerifier((claims, context) -> {
		});
		NimbusJwtDecoder decoder = new NimbusJwtDecoder(processor);
		decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(),
				new JwtClaimValidator<Object>(JwtClaimNames.EXP, exp -> exp != null),
				new JwtClaimValidator<Object>(JwtClaimNames.ISS,
						iss -> iss != null && provider.issuers().contains(iss.toString())),
				new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
						aud -> aud != null && aud.stream().anyMatch(provider.clientIds()::contains)),
				new JwtClaimValidator<String>(JwtClaimNames.SUB,
						sub -> StringUtils.hasText(sub) && sub.length() <= 255)));
		return decoder;
	}

	/** The provider's keys, downloaded when first needed and cached. */
	private static JWKSource<SecurityContext> keys(AuthProvider name, AuthProperties.Provider provider) {
		JWKSource<SecurityContext> published;
		try {
			published = JWKSourceBuilder
				.create(URI.create(provider.jwksUri()).toURL(), new DefaultResourceRetriever(
						KEY_DOWNLOAD_TIMEOUT_MILLIS, KEY_DOWNLOAD_TIMEOUT_MILLIS, KEY_DOWNLOAD_MAX_BYTES))
				.build();
		}
		catch (MalformedURLException ex) {
			throw new IllegalStateException("Invalid JWKS address for " + name + ": " + provider.jwksUri(), ex);
		}
		if (provider.simulatorJwks() == null) {
			return published;
		}
		JWKSet simulator = readJwks(provider.simulatorJwks());
		log.warn("DEVELOPMENT ONLY: accepting simulated {} sign-ins signed with the key in {}. "
				+ "Anyone with that key can sign in as anyone.", name, provider.simulatorJwks());
		return (selector, context) -> {
			List<JWK> found = selector.select(simulator);
			return found.isEmpty() ? published.get(selector, context) : found;
		};
	}

	private static JWKSet readJwks(Path file) {
		if (!Files.isReadable(file)) {
			throw new IllegalStateException("Sign-in simulator key " + file.toAbsolutePath()
					+ " is missing or unreadable. Run scripts/dev-pki.sh to create it.");
		}
		try {
			return JWKSet.load(file.toFile());
		}
		catch (IOException | ParseException ex) {
			throw new IllegalStateException("Cannot read " + file.toAbsolutePath(), ex);
		}
	}

}
