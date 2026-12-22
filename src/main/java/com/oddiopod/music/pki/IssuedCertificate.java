package com.oddiopod.music.pki;

import java.security.cert.X509Certificate;

/**
 * A device certificate the CA just signed.
 *
 * @param certificate     the device certificate
 * @param serialNumberHex its serial number, lower-case hex
 * @param thumbprint      SHA-256 of its DER encoding, lower-case hex
 */
public record IssuedCertificate(X509Certificate certificate, String serialNumberHex, String thumbprint) {
}
