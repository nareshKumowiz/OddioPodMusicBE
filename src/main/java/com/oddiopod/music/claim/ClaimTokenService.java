package com.oddiopod.music.claim;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import com.oddiopod.music.account.UserAccountRepository;
import com.oddiopod.music.account.UserNotFoundException;
import com.oddiopod.music.security.SecretTokens;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Issues and redeems one-time claim tokens (design doc sections 7.2, 7.3 and 8). */
@Service
public class ClaimTokenService {

	private final ClaimTokenRepository tokens;

	private final UserAccountRepository users;

	private final ClaimProperties properties;

	public ClaimTokenService(ClaimTokenRepository tokens, UserAccountRepository users, ClaimProperties properties) {
		this.tokens = tokens;
		this.users = users;
		this.properties = properties;
	}

	@Transactional
	public IssuedClaimToken issue(UUID userId) {
		if (!this.users.existsById(userId)) {
			throw new UserNotFoundException(userId);
		}
		String raw = SecretTokens.generate();
		Instant now = now();
		Instant expiresAt = now.plus(this.properties.ttl());
		this.tokens.save(new ClaimToken(SecretTokens.hash(raw), userId, now, expiresAt));
		return new IssuedClaimToken(raw, expiresAt);
	}

	/**
	 * Checks that the token can be redeemed, without consuming it.
	 * @throws ClaimTokenRejectedException if the token is unknown, used or expired
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW, noRollbackFor = ClaimTokenRejectedException.class)
	public ClaimToken check(String rawToken) {
		String hash = SecretTokens.hash(rawToken);
		ClaimToken token = this.tokens.findById(hash)
			.orElseThrow(() -> new ClaimTokenRejectedException("UNKNOWN", "Claim token is not valid."));
		if (token.getStatus() == ClaimTokenStatus.CONSUMED) {
			throw new ClaimTokenRejectedException("CONSUMED", "Claim token has already been used.");
		}
		if (token.getStatus() == ClaimTokenStatus.EXPIRED || !token.getExpiresAt().isAfter(now())) {
			// Record the expiry so the row shows why it was refused. Separate transaction, so it is
			// kept even though the provisioning request fails.
			this.tokens.markExpired(hash);
			throw new ClaimTokenRejectedException("EXPIRED", "Claim token has expired.");
		}
		return token;
	}

	/**
	 * Consumes the token for {@code deviceId}. Must run inside the provisioning transaction.
	 * @throws ClaimTokenRejectedException if another request consumed it first or it just expired
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void consume(String rawToken, String deviceId) {
		if (this.tokens.consume(SecretTokens.hash(rawToken), deviceId, now()) != 1) {
			throw new ClaimTokenRejectedException("CONSUMED", "Claim token was used or expired while provisioning.");
		}
	}

	private static Instant now() {
		// The database keeps microseconds; truncate so values read back compare equal.
		return Instant.now().truncatedTo(ChronoUnit.MICROS);
	}

}
