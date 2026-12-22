package com.oddiopod.music.pki;

import java.math.BigInteger;
import java.nio.file.Files;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.X500NameBuilder;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.CertIOException;
import org.bouncycastle.cert.X509v3CertificateBuilder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509ExtensionUtils;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * Signs device certificates in-process with BouncyCastle, using an intermediate CA key read from a
 * PEM file. For development and testing: in production the key should live in AWS KMS and never
 * be on the server's disk.
 */
@Component
public class LocalCertificateAuthority implements CertificateAuthority {

	private static final Logger log = LoggerFactory.getLogger(LocalCertificateAuthority.class);

	/** Allows for small clock differences between the server and the pod. */
	private static final Duration BACKDATE = Duration.ofMinutes(5);

	private final SecureRandom random = new SecureRandom();

	private final X509Certificate intermediate;

	private final PrivateKey intermediateKey;

	private final List<X509Certificate> chain;

	private final Duration validity;

	public LocalCertificateAuthority(PkiProperties properties) {
		for (var path : List.of(properties.intermediateCert(), properties.intermediateKey(), properties.rootCert())) {
			if (!Files.isReadable(path)) {
				throw new IllegalStateException("CA file " + path.toAbsolutePath() + " is missing or unreadable. "
						+ "Run scripts/dev-pki.sh to create a dev PKI, or set PKI_DIR.");
			}
		}
		this.intermediate = Certificates.readCertificate(properties.intermediateCert());
		this.intermediateKey = Certificates.readPrivateKey(properties.intermediateKey());
		X509Certificate root = Certificates.readCertificate(properties.rootCert());
		this.chain = List.of(this.intermediate, root);
		this.validity = properties.deviceCertValidity();
		log.info("Device certificates are signed by {} (valid {} days)",
				this.intermediate.getSubjectX500Principal().getName(), this.validity.toDays());
	}

	@Override
	public IssuedCertificate issueDeviceCertificate(String deviceId, PublicKey publicKey) {
		Instant now = Instant.now();
		X500Name subject = new X500NameBuilder(BCStyle.INSTANCE).addRDN(BCStyle.CN, deviceId).build();
		try {
			JcaX509ExtensionUtils extensions = new JcaX509ExtensionUtils();
			X509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(this.intermediate, newSerial(),
					Date.from(now.minus(BACKDATE)), Date.from(now.plus(this.validity)), subject, publicKey)
				.addExtension(Extension.basicConstraints, true, new BasicConstraints(false))
				.addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.digitalSignature))
				.addExtension(Extension.extendedKeyUsage, false, new ExtendedKeyUsage(KeyPurposeId.id_kp_clientAuth))
				.addExtension(Extension.subjectKeyIdentifier, false, extensions.createSubjectKeyIdentifier(publicKey))
				.addExtension(Extension.authorityKeyIdentifier, false,
						extensions.createAuthorityKeyIdentifier(this.intermediate));
			ContentSigner signer = new JcaContentSignerBuilder(signatureAlgorithm()).build(this.intermediateKey);
			X509Certificate certificate = new JcaX509CertificateConverter().getCertificate(builder.build(signer));
			return new IssuedCertificate(certificate, certificate.getSerialNumber().toString(16),
					Certificates.thumbprint(certificate));
		}
		catch (CertIOException | OperatorCreationException | CertificateException | java.security.NoSuchAlgorithmException ex) {
			throw new IllegalStateException("Could not sign the device certificate", ex);
		}
	}

	@Override
	public List<X509Certificate> issuerChain() {
		return this.chain;
	}

	private String signatureAlgorithm() {
		return "EC".equals(this.intermediateKey.getAlgorithm()) ? "SHA256withECDSA" : "SHA256withRSA";
	}

	/** 128 random bits, positive, so the serial is unique and unguessable (RFC 5280: at most 20 bytes). */
	private BigInteger newSerial() {
		return new BigInteger(128, this.random).setBit(127);
	}

}
