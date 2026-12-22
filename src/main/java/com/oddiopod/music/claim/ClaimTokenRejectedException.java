package com.oddiopod.music.claim;

/** The claim token is unknown, already used or expired. */
public class ClaimTokenRejectedException extends RuntimeException {

	private final String reason;

	public ClaimTokenRejectedException(String reason, String message) {
		super(message);
		this.reason = reason;
	}

	/** Short machine-readable reason: UNKNOWN, CONSUMED or EXPIRED. */
	public String getReason() {
		return this.reason;
	}

}
