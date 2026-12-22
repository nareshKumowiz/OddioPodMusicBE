package com.oddiopod.music.pki;

import java.security.PublicKey;
import java.security.cert.X509Certificate;
import java.util.List;

/**
 * Signs device certificates. The dev implementation reads the intermediate key from a PEM file;
 * a production one would sign with an AWS KMS key instead.
 */
public interface CertificateAuthority {

	/** Issues a client certificate with {@code CN=deviceId} for the given public key. */
	IssuedCertificate issueDeviceCertificate(String deviceId, PublicKey publicKey);

	/** The issuer chain for device certificates: intermediate first, then root. */
	List<X509Certificate> issuerChain();

}
