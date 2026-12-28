package com.oddiopod.music.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import com.oddiopod.music.pki.Certificates;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.pkcs.jcajce.JcaPKCS10CertificationRequestBuilder;
import org.bouncycastle.util.io.pem.PemObject;

import org.springframework.test.context.DynamicPropertyRegistry;

/**
 * A throwaway PKI for tests, laid out like the one {@code scripts/dev-pki.sh} creates. Made once
 * per test JVM.
 */
public final class TestPki {

	public static final String CLAIM_CN = "fleet-claim-cert";

	private static final SecureRandom RANDOM = new SecureRandom();

	private static TestPki instance;

	public final Path dir;

	public final KeyPair rootKeys;

	public final X509Certificate root;

	public final KeyPair intermediateKeys;

	public final X509Certificate intermediate;

	public final KeyPair claimKeys;

	public final X509Certificate claim;

	private TestPki() throws Exception {
		this.dir = Files.createTempDirectory("oddiopod-test-pki");
		this.dir.toFile().deleteOnExit();
		this.rootKeys = ecKeys("secp384r1");
		this.root = certificate("CN=Test Root CA", this.rootKeys.getPublic(), null, this.rootKeys, true, null);
		this.intermediateKeys = ecKeys("secp256r1");
		this.intermediate = certificate("CN=Test Device CA", this.intermediateKeys.getPublic(), this.root,
				this.rootKeys, true, null);
		KeyPair serverKeys = ecKeys("secp256r1");
		X509Certificate server = certificate("CN=localhost", serverKeys.getPublic(), this.root, this.rootKeys, false,
				KeyPurposeId.id_kp_serverAuth);
		this.claimKeys = ecKeys("secp256r1");
		this.claim = certificate("CN=" + CLAIM_CN, this.claimKeys.getPublic(), this.intermediate,
				this.intermediateKeys, false, KeyPurposeId.id_kp_clientAuth);

		write("root.crt", this.root);
		write("intermediate.crt", this.intermediate);
		write("intermediate.key", pkcs8(this.intermediateKeys.getPrivate()));
		write("server.crt", server);
		write("server.key", pkcs8(serverKeys.getPrivate()));
		write("claim.crt", this.claim);
		Path jwtSecret = this.dir.resolve("jwt.secret");
		Files.writeString(jwtSecret, "test-secret-test-secret-test-secret");
		jwtSecret.toFile().deleteOnExit();
		Files.writeString(this.dir.resolve("ca-chain.crt"), Certificates.toPem(this.intermediate, this.root));
	}

	public static synchronized TestPki get() {
		if (instance == null) {
			try {
				instance = new TestPki();
			}
			catch (Exception ex) {
				throw new IllegalStateException("Cannot create test PKI", ex);
			}
		}
		return instance;
	}

	/** Points the server's PKI settings at this PKI. Call from a {@code @DynamicPropertySource}. */
	public static void register(DynamicPropertyRegistry registry) {
		registry.add("oddiopod.pki.dir", () -> get().dir.toString());
	}

	public static KeyPair ecKeys(String curve) {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
			generator.initialize(new ECGenParameterSpec(curve));
			return generator.generateKeyPair();
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException(ex);
		}
	}

	public static KeyPair rsaKeys() {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
			generator.initialize(2048);
			return generator.generateKeyPair();
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** A PEM CSR with the given subject (for example {@code CN=esp32-a4cf1289b01c}), signed by {@code keys}. */
	public static String csrPem(String subject, KeyPair keys) {
		try {
			String algorithm = "EC".equals(keys.getPrivate().getAlgorithm()) ? "SHA256withECDSA" : "SHA256withRSA";
			var csr = new JcaPKCS10CertificationRequestBuilder(new X500Name(subject), keys.getPublic())
				.build(new JcaContentSignerBuilder(algorithm).build(keys.getPrivate()));
			return Certificates.toPem(csr);
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** A client certificate with any CN, signed by the test intermediate CA. */
	public X509Certificate clientCertificate(String cn, PublicKey key) {
		try {
			return certificate("CN=" + cn, key, this.intermediate, this.intermediateKeys, false,
					KeyPurposeId.id_kp_clientAuth);
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static X509Certificate certificate(String subject, PublicKey key, X509Certificate issuer,
			KeyPair issuerKeys, boolean ca, KeyPurposeId purpose) throws Exception {
		Instant now = Instant.now();
		X500Name issuerName = issuer == null ? new X500Name(subject)
				: X500Name.getInstance(issuer.getSubjectX500Principal().getEncoded());
		var builder = new JcaX509v3CertificateBuilder(issuerName, new BigInteger(64, RANDOM).setBit(63),
				Date.from(now.minus(Duration.ofMinutes(5))), Date.from(now.plus(Duration.ofDays(30))),
				new X500Name(subject), key)
			.addExtension(Extension.basicConstraints, true, ca ? new BasicConstraints(0) : new BasicConstraints(false))
			.addExtension(Extension.keyUsage, true,
					new KeyUsage(ca ? KeyUsage.keyCertSign | KeyUsage.cRLSign : KeyUsage.digitalSignature));
		if (purpose != null) {
			builder.addExtension(Extension.extendedKeyUsage, false, new ExtendedKeyUsage(purpose));
		}
		if (purpose == KeyPurposeId.id_kp_serverAuth) {
			builder.addExtension(Extension.subjectAlternativeName, false,
					new GeneralNames(new GeneralName(GeneralName.dNSName, "localhost")));
		}
		PrivateKey signingKey = issuerKeys.getPrivate();
		String algorithm = signingKey.getAlgorithm().equals("EC") ? "SHA256withECDSA" : "SHA256withRSA";
		return new JcaX509CertificateConverter()
			.getCertificate(builder.build(new JcaContentSignerBuilder(algorithm).build(signingKey)));
	}

	/** PKCS#8 "PRIVATE KEY", as openssl writes it (keeps the EC curve with the key). */
	private static PemObject pkcs8(PrivateKey key) {
		return new PemObject("PRIVATE KEY", key.getEncoded());
	}

	private void write(String name, Object pemObject) {
		try {
			Path file = this.dir.resolve(name);
			Files.writeString(file, Certificates.toPem(pemObject));
			file.toFile().deleteOnExit();
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

}
