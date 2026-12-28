package com.oddiopod.music.device;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import com.oddiopod.music.account.UserAccountRepository;
import com.oddiopod.music.claim.ClaimToken;
import com.oddiopod.music.claim.ClaimTokenRepository;
import com.oddiopod.music.claim.ClaimTokenService;
import com.oddiopod.music.claim.ClaimTokenStatus;
import com.oddiopod.music.pki.Certificates;
import com.oddiopod.music.security.Roles;
import com.oddiopod.music.security.SecretTokens;
import com.oddiopod.music.support.TestIdTokens;
import com.oddiopod.music.support.TestPki;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.x509;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Phase 1 (sign-in, claim token) and phase 2 (provisioning) through the real security chain. */
@SpringBootTest
@AutoConfigureMockMvc
class OnboardingFlowTests {

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) throws Exception {
		TestPki.register(registry);
		TestIdTokens.register(registry);
		Path music = Files.createTempDirectory("oddiopod-music");
		Files.writeString(music.resolve("song.mp3"), "la la la");
		registry.add("music.storage.dir", music::toString);
	}

	private static final TestPki PKI = TestPki.get();

	@Autowired
	private MockMvc mvc;

	@Autowired
	private ClaimTokenRepository claimTokens;

	@Autowired
	private DeviceRepository devices;

	@Autowired
	private DeviceCertificateRepository certificates;

	@Autowired
	private UserDeviceRepository userDevices;

	@Autowired
	private ClaimTokenService claimTokenService;

	@Autowired
	private UserAccountRepository users;

	@Autowired
	private JdbcTemplate jdbc;

	// ---- Phase 1 --------------------------------------------------------------------------

	@Test
	void claimTokensBelongToTheSignedInUserAndOnlyTheirHashIsStored() throws Exception {
		Instant before = Instant.now();
		Signup signup = signup();

		assertThat(signup.claimToken()).matches("[A-Za-z0-9_-]{43}");
		assertThat(this.claimTokens.findById(signup.claimToken())).isEmpty();
		ClaimToken stored = this.claimTokens.findById(SecretTokens.hash(signup.claimToken())).orElseThrow();
		assertThat(stored.getUserId()).isEqualTo(signup.userId());
		assertThat(stored.getStatus()).isEqualTo(ClaimTokenStatus.UNUSED);
		assertThat(stored.getExpiresAt()).isBetween(before.plus(Duration.ofMinutes(30)).minusSeconds(5),
				Instant.now().plus(Duration.ofMinutes(30)).plusSeconds(5));

		// The user can ask for more, for example after one expired.
		this.mvc.perform(post("/api/v1/users/me/claim-tokens").header(HttpHeaders.AUTHORIZATION, signup.bearer()))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.claimToken").isNotEmpty())
			.andExpect(jsonPath("$.expiresAt").isNotEmpty());
	}

	// ---- Phase 2 --------------------------------------------------------------------------

	@Test
	void provisioningIssuesACertificateAndConsumesTheToken() throws Exception {
		Signup signup = signup();
		String deviceId = newDeviceId();
		KeyPair keys = TestPki.ecKeys("secp256r1");

		String body = provision(TestPki.csrPem("CN=" + deviceId, keys), signup.claimToken())
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.deviceId").value(deviceId))
			.andReturn()
			.getResponse()
			.getContentAsString();

		X509Certificate cert = parse(JsonPath.read(body, "$.certificatePem"));
		assertThat(cert.getSubjectX500Principal().getName()).isEqualTo("CN=" + deviceId);
		assertThat(cert.getIssuerX500Principal()).isEqualTo(PKI.intermediate.getSubjectX500Principal());
		cert.verify(PKI.intermediate.getPublicKey());
		assertThat(cert.getPublicKey()).isEqualTo(keys.getPublic());
		assertThat(cert.getBasicConstraints()).isEqualTo(-1);
		assertThat(cert.getExtendedKeyUsage()).containsExactly("1.3.6.1.5.5.7.3.2");
		assertThat((String) JsonPath.read(body, "$.issuerChainPem")).contains("BEGIN CERTIFICATE");

		Device device = this.devices.findById(deviceId).orElseThrow();
		assertThat(device.getStatus()).isEqualTo(DeviceStatus.ACTIVE);
		List<UserDevice> bindings = this.userDevices.findByDeviceIdOrderByBoundAt(deviceId);
		assertThat(bindings).hasSize(1);
		assertThat(bindings.get(0).getUserId()).isEqualTo(signup.userId());
		assertThat(bindings.get(0).getRole()).isEqualTo(UserDeviceRole.OWNER);
		assertThat(bindings.get(0).getUnboundAt()).isNull();
		List<DeviceCertificate> history = this.certificates.findByDeviceIdOrderByIssuedAt(deviceId);
		assertThat(history).hasSize(1);
		assertThat(history.get(0).getThumbprintSha256()).isEqualTo(Certificates.thumbprint(cert));
		assertThat(history.get(0).getSerialNumber()).isEqualTo(cert.getSerialNumber().toString(16));
		assertThat(history.get(0).isCurrent()).isTrue();
		assertThat(device.getActiveCertThumbprint()).isEqualTo(Certificates.thumbprint(cert));
		assertThat(device.getActiveCertSerial()).isEqualTo(cert.getSerialNumber().toString(16));
		assertThat(device.getActiveCertExpiresAt()).isEqualTo(cert.getNotAfter().toInstant());

		ClaimToken token = this.claimTokens.findById(SecretTokens.hash(signup.claimToken())).orElseThrow();
		assertThat(token.getStatus()).isEqualTo(ClaimTokenStatus.CONSUMED);
		assertThat(token.getDeviceId()).isEqualTo(deviceId);

		String someoneElse = signup().bearer();
		this.mvc.perform(get("/api/v1/users/me/devices").header(HttpHeaders.AUTHORIZATION, someoneElse))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$").isEmpty());
		this.mvc.perform(get("/api/v1/users/me/devices").header(HttpHeaders.AUTHORIZATION, signup.bearer()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].deviceId").value(deviceId))
			.andExpect(jsonPath("$[0].status").value("ACTIVE"));
	}

	@Test
	void claimTokenWorksOnlyOnce() throws Exception {
		Signup signup = signup();
		provision(csr(newDeviceId()), signup.claimToken()).andExpect(status().isCreated());
		provision(csr(newDeviceId()), signup.claimToken()).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.reason").value("CONSUMED"));
	}

	@Test
	void unknownClaimTokenIsRejected() throws Exception {
		provision(csr(newDeviceId()), "made-up-token").andExpect(status().isForbidden())
			.andExpect(jsonPath("$.reason").value("UNKNOWN"));
	}

	@Test
	void expiredClaimTokenIsRejectedAndMarkedExpired() throws Exception {
		Signup signup = signup();
		String hash = SecretTokens.hash(signup.claimToken());
		ClaimToken stored = this.claimTokens.findById(hash).orElseThrow();
		this.claimTokens.delete(stored);
		this.claimTokens.save(new ClaimToken(hash, signup.userId(), Instant.now().minus(Duration.ofDays(2)),
				Instant.now().minus(Duration.ofDays(1))));

		provision(csr(newDeviceId()), signup.claimToken()).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.reason").value("EXPIRED"));
		assertThat(this.claimTokens.findById(hash).orElseThrow().getStatus()).isEqualTo(ClaimTokenStatus.EXPIRED);
	}

	@Test
	void badCsrsAreRejectedAndTheTokenStaysUsable() throws Exception {
		Signup signup = signup();
		KeyPair keys = TestPki.ecKeys("secp256r1");
		provision(TestPki.csrPem("CN=esp32-A4CF1289B01C", keys), signup.claimToken()).andExpect(status().isBadRequest());
		provision(TestPki.csrPem("CN=esp32-1234", keys), signup.claimToken()).andExpect(status().isBadRequest());
		provision(TestPki.csrPem("CN=" + TestPki.CLAIM_CN, keys), signup.claimToken()).andExpect(status().isBadRequest());
		provision(TestPki.csrPem("CN=" + newDeviceId(), TestPki.rsaKeys()), signup.claimToken())
			.andExpect(status().isBadRequest());
		provision(TestPki.csrPem("CN=" + newDeviceId(), TestPki.ecKeys("secp384r1")), signup.claimToken())
			.andExpect(status().isBadRequest());
		provision("-----BEGIN CERTIFICATE REQUEST-----\nnot base64\n-----END CERTIFICATE REQUEST-----\n",
				signup.claimToken())
			.andExpect(status().isBadRequest());
		provision(Certificates.toPem(PKI.claim), signup.claimToken()).andExpect(status().isBadRequest());

		assertThat(this.claimTokens.findById(SecretTokens.hash(signup.claimToken())).orElseThrow().getStatus())
			.isEqualTo(ClaimTokenStatus.UNUSED);
		provision(csr(newDeviceId()), signup.claimToken()).andExpect(status().isCreated());
	}

	@Test
	void csrSignedWithAnotherKeyIsRejected() throws Exception {
		Signup signup = signup();
		// Take the public key from one CSR and the signature from another: the signature check fails.
		String good = csr(newDeviceId());
		String other = csr(newDeviceId());
		var a = new org.bouncycastle.pkcs.PKCS10CertificationRequest(pemBody(good));
		var b = new org.bouncycastle.pkcs.PKCS10CertificationRequest(pemBody(other));
		var forged = new org.bouncycastle.asn1.pkcs.CertificationRequest(a.toASN1Structure().getCertificationRequestInfo(),
				b.toASN1Structure().getSignatureAlgorithm(), b.toASN1Structure().getSignature());
		String forgedPem = Certificates.toPem(new org.bouncycastle.pkcs.PKCS10CertificationRequest(forged));
		provision(forgedPem, signup.claimToken()).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.detail").value("CSR signature is not valid."));
	}

	@Test
	void activeAndRevokedDevicesCannotBeClaimedAgainButUnboundOnesCan() throws Exception {
		String deviceId = newDeviceId();
		provision(csr(deviceId), signup().claimToken()).andExpect(status().isCreated());
		provision(csr(deviceId), signup().claimToken()).andExpect(status().isConflict());

		setStatus(deviceId, DeviceStatus.REVOKED);
		provision(csr(deviceId), signup().claimToken()).andExpect(status().isConflict());

		setStatus(deviceId, DeviceStatus.UNBOUND);
		Signup newOwner = signup();
		provision(csr(deviceId), newOwner.claimToken()).andExpect(status().isCreated());
		Device device = this.devices.findById(deviceId).orElseThrow();
		assertThat(device.getStatus()).isEqualTo(DeviceStatus.ACTIVE);
		// The previous owner and certificate stay on record, closed.
		List<UserDevice> bindings = this.userDevices.findByDeviceIdOrderByBoundAt(deviceId);
		assertThat(bindings).hasSize(2);
		assertThat(bindings.get(0).getUnboundAt()).isNotNull();
		assertThat(bindings.get(1).getUserId()).isEqualTo(newOwner.userId());
		assertThat(bindings.get(1).getUnboundAt()).isNull();
		List<DeviceCertificate> history = this.certificates.findByDeviceIdOrderByIssuedAt(deviceId);
		assertThat(history).extracting(DeviceCertificate::isCurrent).containsExactly(false, true);
		assertThat(history.get(0).getRevokedAt()).isNotNull();
		assertThat(history.get(0).getRevocationReason()).isEqualTo("REPROVISIONED");
	}

	@Test
	void aUserCanHaveOnlyOneActiveDevice() throws Exception {
		Signup signup = signup();
		String first = newDeviceId();
		provision(csr(first), signup.claimToken()).andExpect(status().isCreated());

		String second = newDeviceId();
		String token = this.claimTokenService.issue(signup.userId()).claimToken();
		provision(csr(second), token).andExpect(status().isConflict())
			.andExpect(jsonPath("$.title").value("User already has a device"));
		assertThat(this.devices.existsById(second)).isFalse();
		assertThat(this.claimTokens.findById(SecretTokens.hash(token)).orElseThrow().getStatus())
			.isEqualTo(ClaimTokenStatus.UNUSED);

		// The same user may claim their own pod again once it is unbound, with that same token.
		setStatus(first, DeviceStatus.UNBOUND);
		provision(csr(first), token).andExpect(status().isCreated());
	}

	// ---- mTLS roles -----------------------------------------------------------------------

	@Test
	void provisionNeedsTheClaimCertificate() throws Exception {
		Signup signup = signup();
		String json = "{\"csrPem\":" + quote(csr(newDeviceId())) + ",\"claimToken\":\"" + signup.claimToken() + "\"}";
		this.mvc.perform(post("/api/v1/devices/provision").contentType(MediaType.APPLICATION_JSON).content(json))
			.andExpect(status().isForbidden());
		X509Certificate stranger = PKI.clientCertificate("someone-else", TestPki.ecKeys("secp256r1").getPublic());
		this.mvc
			.perform(post("/api/v1/devices/provision").with(x509(stranger))
				.contentType(MediaType.APPLICATION_JSON)
				.content(json))
			.andExpect(status().isForbidden());
	}

	@Test
	void filesNeedAnActiveDeviceWithItsCurrentCertificate() throws Exception {
		String deviceId = newDeviceId();
		X509Certificate first = provisioned(deviceId, signup());

		this.mvc.perform(get("/api/v1/files").with(x509(first)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].name").value("song.mp3"));
		this.mvc.perform(get("/api/v1/files/song.mp3").with(x509(first))).andExpect(status().isOk());
		assertThat(this.devices.findById(deviceId).orElseThrow().getLastSeenAt()).isNotNull();

		// No certificate, the claim certificate, or a certificate for an unknown device.
		this.mvc.perform(get("/api/v1/files")).andExpect(status().isForbidden());
		this.mvc.perform(get("/api/v1/files").with(x509(PKI.claim))).andExpect(status().isForbidden());
		X509Certificate unknown = PKI.clientCertificate(newDeviceId(), TestPki.ecKeys("secp256r1").getPublic());
		this.mvc.perform(get("/api/v1/files").with(x509(unknown))).andExpect(status().isForbidden());

		// Same CN, but not the certificate on record.
		X509Certificate sameName = PKI.clientCertificate(deviceId, TestPki.ecKeys("secp256r1").getPublic());
		this.mvc.perform(get("/api/v1/files").with(x509(sameName))).andExpect(status().isForbidden());

		// Revoked.
		setStatus(deviceId, DeviceStatus.REVOKED);
		this.mvc.perform(get("/api/v1/files").with(x509(first))).andExpect(status().isForbidden());

		// Unbound, then claimed again: the old certificate stops working, the new one works.
		setStatus(deviceId, DeviceStatus.UNBOUND);
		X509Certificate second = provisioned(deviceId, signup());
		this.mvc.perform(get("/api/v1/files").with(x509(first))).andExpect(status().isForbidden());
		this.mvc.perform(get("/api/v1/files").with(x509(second))).andExpect(status().isOk());
	}

	@Test
	void rolesAreStoredAndDecideWhatAPodMayCall() throws Exception {
		assertThat(this.jdbc.queryForList("select name from roles", String.class)).containsExactlyInAnyOrder(Roles.USER,
				Roles.ADMIN, Roles.DEVICE, Roles.PROVISION);

		Signup signup = signup();
		String deviceId = newDeviceId();
		X509Certificate cert = provisioned(deviceId, signup);
		assertThat(this.users.findById(signup.userId()).orElseThrow().getRole()).isEqualTo(Roles.USER);
		assertThat(this.devices.findById(deviceId).orElseThrow().getRole()).isEqualTo(Roles.DEVICE);
		this.mvc.perform(get("/api/v1/files").with(x509(cert))).andExpect(status().isOk());

		// The stored role is what counts: with another one, the same certificate cannot download.
		this.jdbc.update("update devices set role = ? where device_id = ?", Roles.USER, deviceId);
		this.mvc.perform(get("/api/v1/files").with(x509(cert))).andExpect(status().isForbidden());

		// Only roles in the table can be assigned.
		assertThatThrownBy(() -> this.jdbc.update("update users set role = 'NO_SUCH_ROLE' where id = ?", signup.userId()))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void healthIsOpenAndUnknownPathsAreDenied() throws Exception {
		this.mvc.perform(get("/actuator/health")).andExpect(status().isOk());
		this.mvc.perform(get("/actuator/env")).andExpect(status().isForbidden());
		this.mvc.perform(get("/api/v1/something-else")).andExpect(status().isForbidden());
	}

	private X509Certificate provisioned(String deviceId, Signup owner) throws Exception {
		String body = provision(csr(deviceId), owner.claimToken()).andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();
		return parse(JsonPath.read(body, "$.certificatePem"));
	}

	private void setStatus(String deviceId, DeviceStatus status) {
		Device device = this.devices.findById(deviceId).orElseThrow();
		device.setStatus(status);
		this.devices.save(device);
	}

	private static byte[] pemBody(String pem) {
		String base64 = pem.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", "");
		return java.util.Base64.getDecoder().decode(base64);
	}

	private static String csr(String deviceId) {
		return TestPki.csrPem("CN=" + deviceId, TestPki.ecKeys("secp256r1"));
	}

	// ---- helpers ---------------------------------------------------------------------------

	private ResultActions provision(String csrPem, String claimToken) throws Exception {
		String json = "{\"csrPem\":" + quote(csrPem) + ",\"claimToken\":" + quote(claimToken) + "}";
		return this.mvc.perform(post("/api/v1/devices/provision").with(x509(PKI.claim))
			.contentType(MediaType.APPLICATION_JSON)
			.content(json));
	}

	/** A new app user, signed in with Google, who has asked for a claim token. */
	private Signup signup() throws Exception {
		String email = "user-" + System.nanoTime() + "@example.com";
		String login = TestIdTokens.signIn(this.mvc, email);
		String bearer = TestIdTokens.bearer(login);
		String claim = this.mvc.perform(post("/api/v1/users/me/claim-tokens").header(HttpHeaders.AUTHORIZATION, bearer))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();
		return new Signup(UUID.fromString(JsonPath.read(login, "$.userId")), bearer,
				JsonPath.read(claim, "$.claimToken"));
	}

	static String newDeviceId() {
		return "esp32-" + String.format("%012x", System.nanoTime() & 0xffffffffffffL);
	}

	static X509Certificate parse(String pem) throws Exception {
		return (X509Certificate) CertificateFactory.getInstance("X.509")
			.generateCertificate(new ByteArrayInputStream(pem.getBytes(StandardCharsets.UTF_8)));
	}

	private static String quote(String value) {
		return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "") + "\"";
	}

	record Signup(UUID userId, String bearer, String claimToken) {
	}

}
