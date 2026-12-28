package com.oddiopod.music.auth;

import java.util.UUID;

import com.oddiopod.music.account.EmailAlreadyRegisteredException;
import com.oddiopod.music.account.UserAccount;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

	private final IdTokenVerifier idTokens;

	private final SocialAccountService accounts;

	private final SessionService sessions;

	public AuthController(IdTokenVerifier idTokens, SocialAccountService accounts, SessionService sessions) {
		this.idTokens = idTokens;
		this.accounts = accounts;
		this.sessions = sessions;
	}

	/** Sign-up and sign-in are the same call: the account is created the first time. */
	@PostMapping("/login")
	public LoginResponse login(@Valid @RequestBody LoginRequest request) {
		SocialProfile profile = this.idTokens.verify(request.provider(), request.idToken());
		SocialAccountService.Account account;
		try {
			account = this.accounts.findOrCreate(profile, request.name());
		}
		catch (DataIntegrityViolationException | EmailAlreadyRegisteredException ex) {
			// The same person's first sign-in may have arrived twice at once. If so, the account
			// exists by now and this finds it; otherwise this fails in the same way again.
			account = this.accounts.findOrCreate(profile, request.name());
		}
		UserAccount user = account.user();
		return new LoginResponse(user.getId(), user.getEmail(), user.getDisplayName(), account.created(),
				this.sessions.start(user.getId()));
	}

	@PostMapping("/refresh")
	public IssuedTokens refresh(@Valid @RequestBody RefreshRequest request) {
		return this.sessions.refresh(request.refreshToken());
	}

	@PostMapping("/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void logout(@Valid @RequestBody RefreshRequest request) {
		this.sessions.end(request.refreshToken());
	}

	/** @param name optional. Apple gives the name to the app only, and only the first time */
	public record LoginRequest(@NotNull AuthProvider provider, @NotBlank @Size(max = 8192) String idToken,
			@Size(max = 120) String name) {
	}

	public record LoginResponse(UUID userId, String email, String name, boolean newUser, IssuedTokens tokens) {
	}

	public record RefreshRequest(@NotBlank @Size(max = 256) String refreshToken) {
	}

}
