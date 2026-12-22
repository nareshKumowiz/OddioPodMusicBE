package com.oddiopod.music.device;

public enum DeviceStatus {

	/** Provisioned and allowed to call the device APIs. */
	ACTIVE,

	/** Blocked, for example after a key compromise. Cannot be provisioned again. */
	REVOKED,

	/** Removed by its owner. May be provisioned again with a new claim token. */
	UNBOUND

}
