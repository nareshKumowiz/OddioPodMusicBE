package com.oddiopod.music.account;

import java.util.UUID;

public class UserNotFoundException extends RuntimeException {

	public UserNotFoundException(UUID userId) {
		super("No user with id " + userId);
	}

}
