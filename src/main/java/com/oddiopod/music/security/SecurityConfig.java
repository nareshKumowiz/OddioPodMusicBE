package com.oddiopod.music.security;

import com.oddiopod.music.auth.AccessTokenService;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.Http403ForbiddenEntryPoint;
import org.springframework.security.web.authentication.preauth.x509.SubjectX500PrincipalExtractor;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Who may call what. Pods and the mobile app prove who they are in different ways:
 * <ul>
 * <li><strong>Pods</strong> use a client certificate (design doc sections 4.2 and 7.2). Tomcat runs
 * with {@code client-auth=want}: it verifies any client certificate against the device CA, but also
 * lets the app connect without one. {@link DeviceAuthenticationService} then finds the role.</li>
 * <li><strong>The app</strong> sends {@code Authorization: Bearer <access token>}, checked by
 * {@link AccessTokenService}.</li>
 * </ul>
 */
@Configuration
public class SecurityConfig {

	private static final String USER_API = "/api/v1/users/**";

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, DeviceAuthenticationService devices,
			AccessTokenService accessTokens) throws Exception {
		RequestMatcher userApi = PathPatternRequestMatcher.withDefaults().matcher(USER_API);
		BearerTokenResolver authorizationHeader = new DefaultBearerTokenResolver();
		http.csrf(csrf -> csrf.disable())
			.sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.requestCache(cache -> cache.disable())
			.x509(x509 -> x509.x509PrincipalExtractor(new SubjectX500PrincipalExtractor())
				.authenticationUserDetailsService(devices))
			.oauth2ResourceServer(oauth2 -> oauth2
				// Access tokens count only on the user API. Elsewhere the header is ignored, so an app
				// that sends its expired token along with a refresh request is not refused for it.
				.bearerTokenResolver(request -> userApi.matches(request) ? authorizationHeader.resolve(request) : null)
				.jwt(jwt -> jwt.decoder(accessTokens.decoder()).jwtAuthenticationConverter(accessTokens)))
			.exceptionHandling(errors -> errors
				// 401 tells the app to refresh its access token. Pods get 403.
				.authenticationEntryPoint((request, response, ex) -> {
					AuthenticationEntryPoint entryPoint = userApi.matches(request)
							? new BearerTokenAuthenticationEntryPoint() : new Http403ForbiddenEntryPoint();
					entryPoint.commence(request, response, ex);
				}))
			.authorizeHttpRequests(auth -> auth
				.requestMatchers("/error", "/actuator/health", "/actuator/health/**", "/actuator/info")
				.permitAll()
				.requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout")
				.permitAll()
				.requestMatchers("/api/v1/users/me/**")
				.hasRole(Roles.USER)
				.requestMatchers(HttpMethod.POST, "/api/v1/devices/provision")
				.hasRole(Roles.PROVISION)
				.requestMatchers("/api/v1/files", "/api/v1/files/**")
				.hasRole(Roles.DEVICE)
				.anyRequest()
				.denyAll());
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
