package com.oddiopod.music.auth;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.oddiopod.music.support.TestIdTokens;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/** Without the simulator, as in production: only keys that the provider publishes count. */
class IdTokenVerifierTests {

	private static final RSAKey PUBLISHED = TestIdTokens.newKey("published");

	private final AtomicInteger downloads = new AtomicInteger();

	private HttpServer provider;

	@BeforeEach
	void start() throws Exception {
		this.provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		byte[] keys = new JWKSet(PUBLISHED.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
		this.provider.createContext("/keys", exchange -> {
			this.downloads.incrementAndGet();
			exchange.sendResponseHeaders(200, keys.length);
			exchange.getResponseBody().write(keys);
			exchange.close();
		});
		this.provider.start();
	}

	@AfterEach
	void stop() {
		this.provider.stop(0);
	}

	@Test
	void acceptsThePublishedKeyAndCachesIt() {
		IdTokenVerifier verifier = verifier();
		for (int i = 0; i < 3; i++) {
			assertThat(verifier.verify(AuthProvider.GOOGLE, token(PUBLISHED)))
				.isEqualTo(new SocialProfile(AuthProvider.GOOGLE, "s", "a@example.com", "Test User"));
		}
		assertThat(this.downloads).hasValue(1);
	}

	@Test
	void refusesTheSimulatorKeyHoweverOftenItIsTried() {
		IdTokenVerifier verifier = verifier();
		verifier.verify(AuthProvider.GOOGLE, token(PUBLISHED));
		for (int i = 0; i < 20; i++) {
			assertRefused(verifier, token(TestIdTokens.KEY), HttpStatus.UNAUTHORIZED);
		}
		assertThat(this.downloads.get()).isLessThan(5);
		verifier.verify(AuthProvider.GOOGLE, token(PUBLISHED));
	}

	@Test
	void saysSoWhenTheProviderCannotBeReached() {
		IdTokenVerifier verifier = verifier();
		this.provider.stop(0);
		assertRefused(verifier, token(PUBLISHED), HttpStatus.SERVICE_UNAVAILABLE);
	}

	@Test
	void aProviderWithoutAClientIdIsOff() {
		IdTokenVerifier verifier = new IdTokenVerifier(properties(List.of(" ")));
		assertRefused(verifier, token(PUBLISHED), HttpStatus.BAD_REQUEST);
	}

	private static void assertRefused(IdTokenVerifier verifier, String token, HttpStatus status) {
		assertThatExceptionOfType(SignInException.class)
			.isThrownBy(() -> verifier.verify(AuthProvider.GOOGLE, token))
			.satisfies(ex -> assertThat(ex.getStatus()).isEqualTo(status));
	}

	private static String token(RSAKey key) {
		return TestIdTokens.token(key, TestIdTokens.GOOGLE_ISSUER, "s", "a@example.com", c -> {
		});
	}

	private IdTokenVerifier verifier() {
		return new IdTokenVerifier(properties(List.of(TestIdTokens.CLIENT_ID)));
	}

	private AuthProperties properties(List<String> clientIds) {
		String keys = "http://127.0.0.1:" + this.provider.getAddress().getPort() + "/keys";
		return new AuthProperties(Path.of("unused"), Duration.ofMinutes(15), Duration.ofDays(30), Map.of(
				AuthProvider.GOOGLE,
				new AuthProperties.Provider(List.of(TestIdTokens.GOOGLE_ISSUER), keys, clientIds, null)));
	}

}
