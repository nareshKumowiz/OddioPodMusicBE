package com.oddiopod.music.device;

public class UserAlreadyHasDeviceException extends RuntimeException {

	public UserAlreadyHasDeviceException() {
		super("This user already has an active device. Only one per user is allowed.");
	}

}
