package com.oddiopod.music.auth;

import org.springframework.http.HttpStatus;

public class SignInException extends RuntimeException {

	private final HttpStatus status;

	private final String title;

	private SignInException(HttpStatus status, String title, String message, Throwable cause) {
		super(message, cause);
		this.status = status;
		this.title = title;
	}

	static SignInException invalidIdToken(AuthProvider provider, Throwable cause) {
		return new SignInException(HttpStatus.UNAUTHORIZED, "Sign-in failed",
				"The " + provider + " ID token is not valid. Sign in with " + provider + " again.", cause);
	}

	static SignInException providerNotEnabled(AuthProvider provider) {
		return new SignInException(HttpStatus.BAD_REQUEST, "Sign-in provider not available",
				"Sign-in with " + provider + " is not set up on this server.", null);
	}

	static SignInException providerUnavailable(AuthProvider provider, Throwable cause) {
		return new SignInException(HttpStatus.SERVICE_UNAVAILABLE, "Sign-in provider unavailable",
				"The signing keys of " + provider + " cannot be loaded at the moment. Try again later.", cause);
	}

	static SignInException invalidRefreshToken() {
		return new SignInException(HttpStatus.UNAUTHORIZED, "Refresh token rejected",
				"The refresh token is not valid any more. Sign in again.", null);
	}

	public HttpStatus getStatus() {
		return this.status;
	}

	public String getTitle() {
		return this.title;
	}

}
