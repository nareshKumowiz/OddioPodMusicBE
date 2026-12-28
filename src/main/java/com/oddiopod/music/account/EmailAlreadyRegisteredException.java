package com.oddiopod.music.account;

public class EmailAlreadyRegisteredException extends RuntimeException {

	public EmailAlreadyRegisteredException() {
		super("An account with this email address already exists. Sign in the way you did the first time.");
	}

}
