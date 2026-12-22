package com.oddiopod.music.device;

import java.nio.file.Files;

import com.oddiopod.music.support.TestPki;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.x509;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Dummy user endpoints switched off, and a low provisioning rate limit. */
@SpringBootTest(properties = { "oddiopod.dev-api.enabled=false", "oddiopod.provision.requests-per-minute=3" })
@AutoConfigureMockMvc
class ProductionSettingsTests {

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) throws Exception {
		TestPki.register(registry);
		String music = Files.createTempDirectory("oddiopod-music").toString();
		registry.add("music.storage.dir", () -> music);
	}

	@Autowired
	private MockMvc mvc;

	@Test
	void devUserEndpointsCanBeSwitchedOff() throws Exception {
		this.mvc.perform(post("/api/v1/auth/signup").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"a@example.com\"}")).andExpect(status().isForbidden());
		this.mvc.perform(post("/api/v1/users/x/claim-tokens")).andExpect(status().isForbidden());
		this.mvc.perform(get("/api/v1/users/x/devices")).andExpect(status().isForbidden());
	}

	@Test
	void provisioningIsRateLimitedPerClientAddress() throws Exception {
		String body = "{\"csrPem\":\"x\",\"claimToken\":\"y\"}";
		for (int i = 0; i < 3; i++) {
			this.mvc.perform(post("/api/v1/devices/provision").with(x509(TestPki.get().claim))
				.with(r -> {
					r.setRemoteAddr("10.0.0.7");
					return r;
				})
				.contentType(MediaType.APPLICATION_JSON)
				.content(body)).andExpect(status().isForbidden());
		}
		this.mvc.perform(post("/api/v1/devices/provision").with(x509(TestPki.get().claim)).with(r -> {
			r.setRemoteAddr("10.0.0.7");
			return r;
		}).contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isTooManyRequests())
			.andExpect(header().exists(HttpHeaders.RETRY_AFTER));
		// Another address is not affected.
		this.mvc.perform(post("/api/v1/devices/provision").with(x509(TestPki.get().claim)).with(r -> {
			r.setRemoteAddr("10.0.0.8");
			return r;
		}).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
	}

}
