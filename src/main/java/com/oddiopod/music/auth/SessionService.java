package com.oddiopod.music.auth;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import com.oddiopod.music.security.SecretTokens;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps app users signed in. A short-lived access token goes with every API call; the refresh token
 * gets the next access token and is replaced each time it is used.
 */
@Service
public class SessionService {

	private static final Logger log = LoggerFactory.getLogger(SessionService.class);

	/**
	 * A refresh token may be used again for this long after its first use. Phones lose replies, and
	 * apps send two requests at once; neither should sign the user out. Later than this, a used token
	 * means that someone else has a copy.
	 */
	static final Duration REUSE_GRACE = Duration.ofSeconds(60);

	private final RefreshTokenRepository refreshTokens;

	private final AccessTokenService accessTokens;

	private final AuthProperties properties;

	public SessionService(RefreshTokenRepository refreshTokens, AccessTokenService accessTokens,
			AuthProperties properties) {
		this.refreshTokens = refreshTokens;
		this.accessTokens = accessTokens;
		this.properties = properties;
	}

	@Transactional
	public IssuedTokens start(UUID userId) {
		Instant now = now();
		this.refreshTokens.deleteExpired(userId, now);
		return issue(userId, UUID.randomUUID(), now);
	}

	@Transactional(noRollbackFor = SignInException.class)
	public IssuedTokens refresh(String rawRefreshToken) {
		Instant now = now();
		RefreshToken token = this.refreshTokens.findForUpdate(SecretTokens.hash(rawRefreshToken))
			.orElseThrow(SignInException::invalidRefreshToken);
		if (token.getRevokedAt() != null || !token.getExpiresAt().isAfter(now)) {
			throw SignInException.invalidRefreshToken();
		}
		if (token.getUsedAt() != null && token.getUsedAt().plus(REUSE_GRACE).isBefore(now)) {
			// Kept although the request fails: see noRollbackFor.
			this.refreshTokens.revokeSession(token.getSessionId(), now);
			log.warn("Refresh token of user {} was used again; ended that session", token.getUserId());
			throw SignInException.invalidRefreshToken();
		}
		token.markUsed(now);
		return issue(token.getUserId(), token.getSessionId(), now);
	}

	/** Does nothing if the token is unknown. */
	@Transactional
	public void end(String rawRefreshToken) {
		this.refreshTokens.findForUpdate(SecretTokens.hash(rawRefreshToken))
			.ifPresent(token -> this.refreshTokens.revokeSession(token.getSessionId(), now()));
	}

	private IssuedTokens issue(UUID userId, UUID sessionId, Instant now) {
		String refreshToken = SecretTokens.generate();
		Instant refreshExpiresAt = now.plus(this.properties.refreshTokenTtl());
		this.refreshTokens
			.save(new RefreshToken(SecretTokens.hash(refreshToken), sessionId, userId, now, refreshExpiresAt));
		// JWT times have whole seconds.
		Instant issuedAt = now.truncatedTo(ChronoUnit.SECONDS);
		Instant accessExpiresAt = issuedAt.plus(this.properties.accessTokenTtl());
		return new IssuedTokens(this.accessTokens.issue(userId, issuedAt, accessExpiresAt), accessExpiresAt,
				refreshToken, refreshExpiresAt);
	}

	private static Instant now() {
		// The database keeps microseconds.
		return Instant.now().truncatedTo(ChronoUnit.MICROS);
	}

}
