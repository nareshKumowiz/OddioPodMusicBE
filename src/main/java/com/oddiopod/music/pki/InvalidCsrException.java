package com.oddiopod.music.pki;

public class InvalidCsrException extends RuntimeException {

	public InvalidCsrException(String message) {
		super(message);
	}

	public InvalidCsrException(String message, Throwable cause) {
		super(message, cause);
	}

}
