package com.oddiopod.music.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Date;
import java.util.function.Consumer;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** ID tokens like those from the Google and Apple SDKs, signed with a throwaway key. */
public final class TestIdTokens {

	public static final String CLIENT_ID = "test-client-id";

	public static final String GOOGLE_ISSUER = "https://accounts.google.com";

	public static final String APPLE_ISSUER = "https://appleid.apple.com";

	public static final RSAKey KEY = newKey("test-key");

	private TestIdTokens() {
	}

	/** Switches Google and Apple on and accepts {@link #KEY}. Call from a {@code @DynamicPropertySource}. */
	public static void register(DynamicPropertyRegistry registry) {
		try {
			Path jwks = Files.createTempFile("oddiopod-jwks", ".json");
			jwks.toFile().deleteOnExit();
			Files.writeString(jwks, new JWKSet(KEY.toPublicJWK()).toString());
			for (String provider : new String[] { "google", "apple" }) {
				registry.add("oddiopod.auth.providers." + provider + ".client-ids", () -> CLIENT_ID);
				registry.add("oddiopod.auth.providers." + provider + ".simulator-jwks", jwks::toString);
				// Never call the real provider from a test.
				registry.add("oddiopod.auth.providers." + provider + ".jwks-uri", () -> "http://127.0.0.1:1/keys");
			}
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	public static RSAKey newKey(String id) {
		try {
			return new RSAKeyGenerator(2048).keyID(id).generate();
		}
		catch (JOSEException ex) {
			throw new IllegalStateException(ex);
		}
	}

	public static String google(String subject, String email, Consumer<JWTClaimsSet.Builder> changes) {
		return token(KEY, GOOGLE_ISSUER, subject, email, changes);
	}

	public static String google(String subject, String email) {
		return google(subject, email, claims -> {
		});
	}

	public static String token(RSAKey key, String issuer, String subject, String email,
			Consumer<JWTClaimsSet.Builder> changes) {
		Instant now = Instant.now();
		JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder().issuer(issuer)
			.audience(CLIENT_ID)
			.subject(subject)
			.claim("email", email)
			.claim("email_verified", true)
			.claim("name", "Test User")
			.issueTime(Date.from(now))
			.expirationTime(Date.from(now.plusSeconds(3600)));
		changes.accept(claims);
		try {
			SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
					claims.build());
			jwt.sign(new RSASSASigner(key));
			return jwt.serialize();
		}
		catch (JOSEException ex) {
			throw new IllegalStateException(ex);
		}
	}

	public static String loginJson(String provider, String idToken) {
		return "{\"provider\":\"" + provider + "\",\"idToken\":\"" + idToken + "\"}";
	}

	public static String signIn(MockMvc mvc, String email) throws Exception {
		return mvc
			.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content(loginJson("GOOGLE", google("sub-" + email, email))))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
	}

	public static String bearer(String loginBody) {
		return "Bearer " + JsonPath.read(loginBody, "$.tokens.accessToken");
	}

}
