package com.oddiopod.music.pki;

import java.io.IOException;
import java.io.StringReader;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.regex.Pattern;

import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.sec.SECObjectIdentifiers;
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo;
import org.bouncycastle.asn1.x9.X9ObjectIdentifiers;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.operator.OperatorCreationException;
import org.bouncycastle.operator.jcajce.JcaContentVerifierProviderBuilder;
import org.bouncycastle.pkcs.PKCS10CertificationRequest;
import org.bouncycastle.pkcs.PKCSException;

/**
 * A pod's certificate signing request, checked:
 * <ul>
 * <li>it is one PEM {@code CERTIFICATE REQUEST} and its signature is valid (proves the pod holds
 * the private key);</li>
 * <li>the key is ECDSA P-256;</li>
 * <li>the subject has exactly one CN, of the form {@code esp32-} followed by the 12 lower-case hex
 * digits of the eFuse MAC.</li>
 * </ul>
 *
 * @param deviceId  the CN, used as the device id
 * @param publicKey the pod's public key
 */
public record DeviceCsr(String deviceId, PublicKey publicKey) {

	public static final Pattern DEVICE_ID = Pattern.compile("esp32-[0-9a-f]{12}");

	public static DeviceCsr parse(String pem) {
		PKCS10CertificationRequest csr = readCsr(pem);
		SubjectPublicKeyInfo keyInfo = csr.getSubjectPublicKeyInfo();
		if (!X9ObjectIdentifiers.id_ecPublicKey.equals(keyInfo.getAlgorithm().getAlgorithm())
				|| !(keyInfo.getAlgorithm().getParameters() instanceof ASN1ObjectIdentifier curve)
				|| !SECObjectIdentifiers.secp256r1.equals(curve)) {
			throw new InvalidCsrException("CSR key must be ECDSA P-256 (secp256r1).");
		}
		PublicKey publicKey = toPublicKey(keyInfo);
		try {
			if (!csr.isSignatureValid(new JcaContentVerifierProviderBuilder().build(publicKey))) {
				throw new InvalidCsrException("CSR signature is not valid.");
			}
		}
		catch (OperatorCreationException | PKCSException ex) {
			throw new InvalidCsrException("CSR signature cannot be checked.", ex);
		}
		String cn = Certificates.commonName(csr.getSubject());
		if (cn == null || !DEVICE_ID.matcher(cn).matches()) {
			throw new InvalidCsrException("CSR subject must be exactly CN=esp32-<12 lower-case hex digits of the MAC>, "
					+ "for example CN=esp32-a4cf1289b01c. Got: " + csr.getSubject());
		}
		return new DeviceCsr(cn, publicKey);
	}

	/** Uses the JDK's own EC key factory, so no BouncyCastle security provider is needed. */
	private static PublicKey toPublicKey(SubjectPublicKeyInfo keyInfo) {
		try {
			return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(keyInfo.getEncoded()));
		}
		catch (IOException | GeneralSecurityException ex) {
			throw new InvalidCsrException("CSR public key cannot be read.", ex);
		}
	}

	private static PKCS10CertificationRequest readCsr(String pem) {
		if (pem == null || pem.isBlank()) {
			throw new InvalidCsrException("csrPem is empty.");
		}
		try (PEMParser parser = new PEMParser(new StringReader(pem))) {
			Object first = parser.readObject();
			if (!(first instanceof PKCS10CertificationRequest csr)) {
				throw new InvalidCsrException("csrPem must contain a PEM CERTIFICATE REQUEST.");
			}
			if (parser.readObject() != null) {
				throw new InvalidCsrException("csrPem must contain exactly one CERTIFICATE REQUEST.");
			}
			return csr;
		}
		catch (IOException | RuntimeException ex) {
			if (ex instanceof InvalidCsrException invalid) {
				throw invalid;
			}
			throw new InvalidCsrException("csrPem is not a valid PEM CERTIFICATE REQUEST.", ex);
		}
	}

}
