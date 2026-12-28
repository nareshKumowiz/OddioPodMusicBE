package com.oddiopod.music.auth;

import java.time.Instant;

/** A new pair of tokens for the app. The raw refresh token exists only here; the server keeps a hash. */
public record IssuedTokens(String accessToken, Instant accessTokenExpiresAt, String refreshToken,
		Instant refreshTokenExpiresAt) {
}
