package com.oddiopod.music.auth;

/**
 * What a provider's ID token says about the person, after the token has been checked.
 *
 * @param subject the provider's permanent id for the person
 * @param email   lower-case email, or null if there is none or the provider has not verified it
 */
public record SocialProfile(AuthProvider provider, String subject, String email, String name) {
}
