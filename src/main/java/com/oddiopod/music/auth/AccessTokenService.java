package com.oddiopod.music.auth;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.oddiopod.music.account.UserAccount;
import com.oddiopod.music.account.UserAccountRepository;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;

/**
 * Our own access tokens: JWTs with the user's id, signed with a secret that only this server has.
 * The token holds no role. The role is read from the database on every request, as it is for pods.
 */
@Service
public class AccessTokenService implements Converter<Jwt, AbstractAuthenticationToken> {

	private static final String ISSUER = "oddiopod";

	private static final int MIN_SECRET_BYTES = 32;

	private final UserAccountRepository users;

	private final JwtEncoder encoder;

	private final NimbusJwtDecoder decoder;

	public AccessTokenService(AuthProperties properties, UserAccountRepository users) {
		this.users = users;
		SecretKey key = readSecret(properties.jwtSecretFile());
		this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
		this.decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
		this.decoder.setJwtValidator(
				new DelegatingOAuth2TokenValidator<>(new JwtTimestampValidator(), new JwtIssuerValidator(ISSUER)));
	}

	String issue(UUID userId, Instant issuedAt, Instant expiresAt) {
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.issuer(ISSUER)
			.subject(userId.toString())
			.issuedAt(issuedAt)
			.expiresAt(expiresAt)
			.build();
		return this.encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
			.getTokenValue();
	}

	public JwtDecoder decoder() {
		return this.decoder;
	}

	@Override
	public AbstractAuthenticationToken convert(Jwt token) {
		UserAccount user = this.users.findById(UUID.fromString(token.getSubject()))
			.orElseThrow(() -> new InvalidBearerTokenException("Unknown user"));
		return new JwtAuthenticationToken(token, List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole())),
				user.getId().toString());
	}

	private static SecretKey readSecret(Path file) {
		if (!Files.isReadable(file)) {
			throw new IllegalStateException("Access token secret " + file.toAbsolutePath()
					+ " is missing or unreadable. Run scripts/dev-pki.sh to create one, or set JWT_SECRET_FILE.");
		}
		try {
			byte[] secret = Files.readString(file).strip().getBytes(StandardCharsets.UTF_8);
			if (secret.length < MIN_SECRET_BYTES) {
				throw new IllegalStateException("The access token secret in " + file.toAbsolutePath()
						+ " is too short: it needs at least " + MIN_SECRET_BYTES + " characters.");
			}
			return new SecretKeySpec(secret, "HmacSHA256");
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Cannot read " + file, ex);
		}
	}

}
