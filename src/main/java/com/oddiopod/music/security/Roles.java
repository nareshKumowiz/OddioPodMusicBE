package com.oddiopod.music.security;

public final class Roles {

	/** Holder of the shared claim certificate: may only call POST /api/v1/devices/provision. */
	public static final String PROVISION = "PROVISION";

	/** A provisioned, ACTIVE pod using its own certificate. */
	public static final String DEVICE = "DEVICE";

	private Roles() {
	}

}
