package com.oddiopod.music.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.preauth.x509.SubjectX500PrincipalExtractor;

/**
 * mTLS authorization (design doc section 4.2 and 7.2).
 * <p>
 * Tomcat runs with {@code client-auth=want}: it verifies any client certificate against the device
 * CA, but also lets the mobile app connect without one. Spring Security then maps the verified
 * certificate to a role in {@link DeviceAuthenticationService}.
 */
@Configuration
public class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, DeviceAuthenticationService devices,
			@Value("${oddiopod.dev-api.enabled:true}") boolean devApiEnabled) throws Exception {
		http.csrf(csrf -> csrf.disable())
			.sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.requestCache(cache -> cache.disable())
			.x509(x509 -> x509.x509PrincipalExtractor(new SubjectX500PrincipalExtractor())
				.authenticationUserDetailsService(devices))
			.authorizeHttpRequests(auth -> {
				auth.requestMatchers("/error", "/actuator/health", "/actuator/health/**", "/actuator/info")
					.permitAll();
				if (devApiEnabled) {
					// Dummy user endpoints for testing onboarding; see SignupController.
					auth.requestMatchers(HttpMethod.POST, "/api/v1/auth/signup", "/api/v1/users/*/claim-tokens")
						.permitAll()
						.requestMatchers(HttpMethod.GET, "/api/v1/users/*/devices")
						.permitAll();
				}
				auth.requestMatchers(HttpMethod.POST, "/api/v1/devices/provision")
					.hasRole(Roles.PROVISION)
					.requestMatchers("/api/v1/files", "/api/v1/files/**")
					.hasRole(Roles.DEVICE)
					.anyRequest()
					.denyAll();
			});
		return http.build();
	}

	/** No username/password login exists; this keeps Spring Boot from creating a default user. */
	@Bean
	UserDetailsService noPasswordLogin() {
		return username -> {
			throw new UsernameNotFoundException(username);
		};
	}

	@Bean
	FilterRegistrationBean<ProvisionRateLimitFilter> provisionRateLimitFilter(
			@Value("${oddiopod.provision.requests-per-minute:10}") int requestsPerMinute) {
		FilterRegistrationBean<ProvisionRateLimitFilter> registration = new FilterRegistrationBean<>(
				new ProvisionRateLimitFilter(requestsPerMinute));
		registration.addUrlPatterns("/api/v1/devices/provision");
		// Before Spring Security (order -100), so floods are cut off before any database lookup.
		registration.setOrder(-200);
		return registration;
	}

}
