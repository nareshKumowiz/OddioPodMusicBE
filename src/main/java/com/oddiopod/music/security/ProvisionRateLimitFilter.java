package com.oddiopod.music.security;

import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Limits {@code POST /api/v1/devices/provision} per client IP, because every pod shares the claim
 * certificate (design doc section 7.2). A fixed one-minute window kept in memory: good enough for
 * one server; several servers behind a load balancer would need a shared store such as Redis.
 */
public class ProvisionRateLimitFilter extends OncePerRequestFilter {

	private static final long WINDOW_MILLIS = Duration.ofMinutes(1).toMillis();

	private final int requestsPerMinute;

	private final ConcurrentMap<String, Window> windows = new ConcurrentHashMap<>();

	public ProvisionRateLimitFilter(int requestsPerMinute) {
		this.requestsPerMinute = requestsPerMinute;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !"POST".equals(request.getMethod()) || !"/api/v1/devices/provision".equals(request.getRequestURI());
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		long now = System.currentTimeMillis();
		long windowStart = now - (now % WINDOW_MILLIS);
		if (this.windows.size() > 10_000) {
			this.windows.values().removeIf(w -> w.start < windowStart);
		}
		Window window = this.windows.compute(request.getRemoteAddr(),
				(ip, current) -> (current == null || current.start != windowStart) ? new Window(windowStart, 1)
						: new Window(windowStart, current.count + 1));
		if (window.count > this.requestsPerMinute) {
			long retryAfter = Math.max(1, (windowStart + WINDOW_MILLIS - now) / 1000);
			response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
			response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter));
			response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
			response.getWriter()
				.write("{\"type\":\"about:blank\",\"title\":\"Too Many Requests\",\"status\":429,"
						+ "\"detail\":\"Too many provisioning requests from this address. Retry in " + retryAfter
						+ " seconds.\"}");
			return;
		}
		chain.doFilter(request, response);
	}

	private record Window(long start, int count) {
	}

}
