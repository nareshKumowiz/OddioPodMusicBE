package com.oddiopod.music.device;

public class DeviceAlreadyRegisteredException extends RuntimeException {

	public DeviceAlreadyRegisteredException(String deviceId, DeviceStatus status) {
		super("Device " + deviceId + " is already registered (status " + status + ").");
	}

}
