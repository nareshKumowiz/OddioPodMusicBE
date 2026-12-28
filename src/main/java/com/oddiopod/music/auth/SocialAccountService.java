package com.oddiopod.music.auth;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import com.oddiopod.music.account.EmailAlreadyRegisteredException;
import com.oddiopod.music.account.UserAccount;
import com.oddiopod.music.account.UserAccountRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
public class SocialAccountService {

	private static final int MAX_NAME_LENGTH = 120;

	private final UserIdentityRepository identities;

	private final UserAccountRepository users;

	public SocialAccountService(UserIdentityRepository identities, UserAccountRepository users) {
		this.identities = identities;
		this.users = users;
	}

	/**
	 * @param nameFromApp used for a new user if the ID token has no name
	 * @throws EmailAlreadyRegisteredException if another account has this email. The two are not joined
	 * automatically, because that would let one provider account open the other's
	 */
	@Transactional
	public Account findOrCreate(SocialProfile profile, String nameFromApp) {
		Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
		Optional<UserIdentity> known = this.identities.findByProviderAndSubject(profile.provider(), profile.subject());
		if (known.isPresent()) {
			known.get().loggedIn(now);
			return new Account(this.users.findById(known.get().getUserId()).orElseThrow(), false);
		}
		if (profile.email() != null && this.users.existsByEmailIgnoreCase(profile.email())) {
			throw new EmailAlreadyRegisteredException();
		}
		UserAccount user = this.users.saveAndFlush(new UserAccount(profile.email(), name(profile, nameFromApp), now));
		this.identities.saveAndFlush(new UserIdentity(user.getId(), profile.provider(), profile.subject(), now));
		return new Account(user, true);
	}

	private static String name(SocialProfile profile, String nameFromApp) {
		String name = StringUtils.hasText(profile.name()) ? profile.name() : nameFromApp;
		if (!StringUtils.hasText(name)) {
			return null;
		}
		name = name.strip();
		return name.length() <= MAX_NAME_LENGTH ? name : name.substring(0, MAX_NAME_LENGTH);
	}

	public record Account(UserAccount user, boolean created) {
	}

}
