package com.oddiopod.music.claim;

import java.time.Instant;

/** A newly issued claim token. {@code claimToken} is the raw value; it is shown once and never stored. */
public record IssuedClaimToken(String claimToken, Instant expiresAt) {
}
