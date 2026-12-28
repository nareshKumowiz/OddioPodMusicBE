package com.oddiopod.music.security;

/** Role names. Each one is a row in the {@code roles} table. */
public final class Roles {

	public static final String USER = "USER";

	/** No API uses this yet. */
	public static final String ADMIN = "ADMIN";

	/** Holder of the shared claim certificate: may only call POST /api/v1/devices/provision. */
	public static final String PROVISION = "PROVISION";

	/** A provisioned, ACTIVE pod using its own certificate. */
	public static final String DEVICE = "DEVICE";

	private Roles() {
	}

}
