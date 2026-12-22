package com.oddiopod.music.account;

public class EmailAlreadyRegisteredException extends RuntimeException {

	public EmailAlreadyRegisteredException(String email) {
		super("A user with email " + email
				+ " already exists. Ask for a new claim token with POST /api/v1/users/{userId}/claim-tokens.");
	}

}
