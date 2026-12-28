package com.oddiopod.music.auth;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.oddiopod.music.account.UserAccountRepository;
import com.oddiopod.music.security.Roles;
import com.oddiopod.music.security.SecretTokens;
import com.oddiopod.music.support.TestIdTokens;
import com.oddiopod.music.support.TestPki;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.oddiopod.music.support.TestIdTokens.bearer;
import static com.oddiopod.music.support.TestIdTokens.google;
import static com.oddiopod.music.support.TestIdTokens.loginJson;
import static com.oddiopod.music.support.TestIdTokens.signIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.x509;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Sign-in with a provider's ID token, access and refresh tokens, and who may use the user API. */
@SpringBootTest
@AutoConfigureMockMvc
class SignInFlowTests {

	private static final String DEVICES = "/api/v1/users/me/devices";

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) throws Exception {
		TestPki.register(registry);
		TestIdTokens.register(registry);
		String music = Files.createTempDirectory("oddiopod-music").toString();
		registry.add("music.storage.dir", () -> music);
	}

	@Autowired
	private MockMvc mvc;

	@Autowired
	private UserAccountRepository users;

	@Autowired
	private UserIdentityRepository identities;

	@Autowired
	private RefreshTokenRepository refreshTokens;

	@Autowired
	private AccessTokenService accessTokens;

	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void firstSignInCreatesTheUserAndTheNextOneFindsThem() throws Exception {
		String email = newEmail();
		String subject = "sub-" + email;
		String first = login("GOOGLE", google(subject, email.toUpperCase())).andExpect(status().isOk())
			.andExpect(jsonPath("$.newUser").value(true))
			.andExpect(jsonPath("$.email").value(email))
			.andExpect(jsonPath("$.name").value("Test User"))
			.andReturn()
			.getResponse()
			.getContentAsString();
		UUID userId = UUID.fromString(JsonPath.read(first, "$.userId"));
		assertThat(this.users.findById(userId).orElseThrow().getRole()).isEqualTo(Roles.USER);

		// Same Google account, but the person has changed their email address there.
		login("GOOGLE", google(subject, newEmail())).andExpect(status().isOk())
			.andExpect(jsonPath("$.newUser").value(false))
			.andExpect(jsonPath("$.userId").value(userId.toString()));

		String refreshToken = JsonPath.read(first, "$.tokens.refreshToken");
		assertThat(this.refreshTokens.existsById(refreshToken)).isFalse();
		assertThat(this.refreshTokens.existsById(SecretTokens.hash(refreshToken))).isTrue();
	}

	@Test
	void invalidIdTokensAreRefused() throws Exception {
		String email = newEmail();
		String valid = google("s", email);
		String[] parts = valid.split("\\.");
		String otherPerson = google("another-person", email).split("\\.")[1];
		JWTClaimsSet claims = SignedJWT.parse(valid).getJWTClaimsSet();
		// Signed with the public key as if it were a shared secret, and not signed at all.
		SignedJWT hmac = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS256).keyID("test-key").build(), claims);
		hmac.sign(new MACSigner(TestIdTokens.KEY.toPublicJWK().toString().getBytes(StandardCharsets.UTF_8)));

		List<String> invalid = List.of("not-a-token", new PlainJWT(claims).serialize(), hmac.serialize(),
				parts[0] + "." + otherPerson + "." + parts[2],
				TestIdTokens.token(TestIdTokens.newKey("test-key"), TestIdTokens.GOOGLE_ISSUER, "s", email, c -> {
				}), google("s", email, c -> c.audience("another-app")), google("s", email, c -> c.audience((String) null)),
				google("s", email, c -> c.issuer("https://evil.example.com")),
				google("s", email, c -> c.issuer(TestIdTokens.APPLE_ISSUER)),
				google("s", email, c -> c.expirationTime(Date.from(Instant.now().minusSeconds(600)))),
				google("s", email, c -> c.expirationTime(null)), google(null, email));
		for (String token : invalid) {
			login("GOOGLE", token).andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.title").value("Sign-in failed"));
		}
		assertThat(this.users.existsByEmailIgnoreCase(email)).isFalse();

		login("GOOGLE", "").andExpect(status().isBadRequest());
		login("TWITTER", valid).andExpect(status().isBadRequest());
	}

	@Test
	void anotherProviderCannotOpenAnAccountThroughItsEmail() throws Exception {
		String email = newEmail();
		signIn(this.mvc, email);
		login("APPLE", apple("apple-" + email, email)).andExpect(status().isConflict())
			.andExpect(jsonPath("$.title").value("Email already registered"));
		login("GOOGLE", google("another-google-account", email)).andExpect(status().isConflict());
	}

	@Test
	void appleWorksWithOnlySettingsAndTheAppMaySupplyTheName() throws Exception {
		String email = newEmail();
		String token = TestIdTokens.token(TestIdTokens.KEY, TestIdTokens.APPLE_ISSUER, "apple-" + email, email,
				c -> c.claim("name", null).claim("email_verified", "true"));
		this.mvc
			.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"provider\":\"APPLE\",\"idToken\":\"" + token + "\",\"name\":\"From The App\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.email").value(email))
			.andExpect(jsonPath("$.name").value("From The App"));
	}

	@Test
	void unverifiedAndMissingEmailsAreNotSaved() throws Exception {
		String email = newEmail();
		login("GOOGLE", google("unverified-" + email, email, c -> c.claim("email_verified", false)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.email").isEmpty());
		login("GOOGLE", google("missing-" + email, null)).andExpect(status().isOk())
			.andExpect(jsonPath("$.email").isEmpty());
		// So the real owner of the address can still sign up.
		assertThat(JsonPath.<Boolean>read(signIn(this.mvc, email), "$.newUser")).isTrue();
	}

	@Test
	void simultaneousFirstSignInsCreateOneUser() throws Exception {
		int requests = 6;
		ExecutorService pool = Executors.newFixedThreadPool(requests);
		try {
			for (int round = 0; round < 5; round++) {
				// With an email, and without one: different database rules stop the duplicates.
				String subject = "twice-" + System.nanoTime();
				String token = google(subject, round % 2 == 0 ? newEmail() : null);
				CountDownLatch start = new CountDownLatch(1);
				List<Future<String>> replies = new ArrayList<>();
				for (int i = 0; i < requests; i++) {
					replies.add(pool.submit(() -> {
						start.await();
						return login("GOOGLE", token).andExpect(status().isOk())
							.andReturn()
							.getResponse()
							.getContentAsString();
					}));
				}
				start.countDown();
				List<String> userIds = new ArrayList<>();
				for (Future<String> reply : replies) {
					userIds.add(JsonPath.read(reply.get(), "$.userId"));
				}
				assertThat(userIds).hasSize(requests).containsOnly(userIds.get(0));
			}
		}
		finally {
			pool.shutdownNow();
		}
	}

	@Test
	void theUserApiNeedsAValidAccessToken() throws Exception {
		String email = newEmail();
		String login = signIn(this.mvc, email);
		UUID userId = UUID.fromString(JsonPath.read(login, "$.userId"));
		devices(bearer(login)).andExpect(status().isOk());

		this.mvc.perform(get(DEVICES))
			.andExpect(status().isUnauthorized())
			.andExpect(header().exists(HttpHeaders.WWW_AUTHENTICATE));
		this.mvc.perform(post("/api/v1/users/me/claim-tokens")).andExpect(status().isUnauthorized());
		devices("Bearer " + google("sub-" + email, email)).andExpect(status().isUnauthorized());
		devices("Bearer " + JsonPath.read(login, "$.tokens.refreshToken")).andExpect(status().isUnauthorized());
		Instant past = Instant.now().minusSeconds(3600);
		devices("Bearer " + this.accessTokens.issue(userId, past, past.plusSeconds(900)))
			.andExpect(status().isUnauthorized());
		devices("Bearer " + this.accessTokens.issue(UUID.randomUUID(), Instant.now(), Instant.now().plusSeconds(900)))
			.andExpect(status().isUnauthorized());

		// The role comes from the database, so a change applies to a token that is already out.
		this.jdbc.update("update users set role = ? where id = ?", Roles.DEVICE, userId);
		devices(bearer(login)).andExpect(status().isForbidden());
	}

	@Test
	void podsAndAppUsersCannotUseEachOthersApis() throws Exception {
		String login = signIn(this.mvc, newEmail());
		this.mvc.perform(get("/api/v1/files").header(HttpHeaders.AUTHORIZATION, bearer(login)))
			.andExpect(status().isForbidden());
		this.mvc.perform(get(DEVICES).with(x509(TestPki.get().claim))).andExpect(status().isForbidden());
	}

	@Test
	void refreshReplacesTheTokenAndForgivesALostReply() throws Exception {
		String first = JsonPath.read(signIn(this.mvc, newEmail()), "$.tokens.refreshToken");
		String second = refreshed(first);
		assertThat(second).isNotEqualTo(first);

		// The app never got the reply, so it sends the same token again shortly after.
		String again = refreshed(first);
		assertThat(again).isNotIn(first, second);
		refreshed(second);
		refreshed(again);
	}

	@Test
	void reusingAnOldRefreshTokenEndsThatSessionOnly() throws Exception {
		String email = newEmail();
		String otherPhone = JsonPath.read(signIn(this.mvc, email), "$.tokens.refreshToken");
		String stolen = JsonPath.read(signIn(this.mvc, email), "$.tokens.refreshToken");
		String current = refreshed(stolen);
		this.jdbc.update("update refresh_tokens set used_at = used_at - interval '2 minutes' where token_hash = ?",
				SecretTokens.hash(stolen));

		refresh(stolen).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.title").value("Refresh token rejected"));
		refresh(current).andExpect(status().isUnauthorized());
		refreshed(otherPhone);
	}

	@Test
	void expiredUnknownAndLoggedOutRefreshTokensAreRefused() throws Exception {
		String login = signIn(this.mvc, newEmail());
		String token = JsonPath.read(login, "$.tokens.refreshToken");
		refresh("unknown").andExpect(status().isUnauthorized());

		String next = refreshed(token);
		this.mvc.perform(post("/api/v1/auth/logout").contentType(MediaType.APPLICATION_JSON).content(refreshJson(next)))
			.andExpect(status().isNoContent());
		refresh(next).andExpect(status().isUnauthorized());
		refresh(token).andExpect(status().isUnauthorized());

		String expired = JsonPath.read(signIn(this.mvc, newEmail()), "$.tokens.refreshToken");
		this.jdbc.update("update refresh_tokens set expires_at = now() - interval '1 second' where token_hash = ?",
				SecretTokens.hash(expired));
		refresh(expired).andExpect(status().isUnauthorized());
	}

	@Test
	void anExpiredAccessTokenDoesNotBlockTheRefreshRequest() throws Exception {
		String login = signIn(this.mvc, newEmail());
		Instant past = Instant.now().minusSeconds(3600);
		String expired = this.accessTokens.issue(UUID.fromString(JsonPath.read(login, "$.userId")), past,
				past.plusSeconds(900));
		this.mvc
			.perform(post("/api/v1/auth/refresh").header(HttpHeaders.AUTHORIZATION, "Bearer " + expired)
				.contentType(MediaType.APPLICATION_JSON)
				.content(refreshJson(JsonPath.read(login, "$.tokens.refreshToken"))))
			.andExpect(status().isOk());
	}

	// ---- helpers ---------------------------------------------------------------------------

	private ResultActions login(String provider, String idToken) throws Exception {
		return this.mvc.perform(
				post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(loginJson(provider, idToken)));
	}

	private ResultActions devices(String authorization) throws Exception {
		return this.mvc.perform(get(DEVICES).header(HttpHeaders.AUTHORIZATION, authorization));
	}

	private ResultActions refresh(String token) throws Exception {
		return this.mvc
			.perform(post("/api/v1/auth/refresh").contentType(MediaType.APPLICATION_JSON).content(refreshJson(token)));
	}

	private String refreshed(String token) throws Exception {
		return JsonPath.read(refresh(token).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
				"$.refreshToken");
	}

	private static String apple(String subject, String email) {
		return TestIdTokens.token(TestIdTokens.KEY, TestIdTokens.APPLE_ISSUER, subject, email, c -> {
		});
	}

	private static String refreshJson(String token) {
		return "{\"refreshToken\":\"" + token + "\"}";
	}

	private static String newEmail() {
		return "user-" + System.nanoTime() + "@example.com";
	}

}
