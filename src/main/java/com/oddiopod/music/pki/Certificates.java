package com.oddiopod.music.pki;

import java.io.IOException;
import java.io.Reader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.PrivateKey;
import java.security.cert.CertificateEncodingException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.HexFormat;
import java.util.List;

import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import org.bouncycastle.asn1.x500.RDN;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.style.BCStyle;
import org.bouncycastle.asn1.x500.style.IETFUtils;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.openssl.PEMKeyPair;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;

/** PEM reading and writing, thumbprints and CN helpers. */
public final class Certificates {

	private Certificates() {
	}

	/** SHA-256 of the certificate's DER encoding, lower-case hex. */
	public static String thumbprint(X509Certificate certificate) {
		try {
			return HexFormat.of()
				.formatHex(MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded()));
		}
		catch (CertificateEncodingException | NoSuchAlgorithmException ex) {
			throw new IllegalStateException("Cannot compute certificate thumbprint", ex);
		}
	}

	/** The single CN in a name, or null if there is none or more than one. */
	public static String commonName(X500Name name) {
		RDN[] rdns = name.getRDNs(BCStyle.CN);
		if (rdns.length != 1 || rdns[0].isMultiValued()) {
			return null;
		}
		return IETFUtils.valueToString(rdns[0].getFirst().getValue());
	}

	public static String toPem(Object... objects) {
		StringWriter out = new StringWriter();
		try (JcaPEMWriter writer = new JcaPEMWriter(out)) {
			for (Object object : objects) {
				writer.writeObject(object);
			}
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
		return out.toString();
	}

	public static String toPem(List<X509Certificate> certificates) {
		return toPem(certificates.toArray());
	}

	public static X509Certificate readCertificate(Path path) {
		try (Reader reader = Files.newBufferedReader(path); PEMParser parser = new PEMParser(reader)) {
			Object object = parser.readObject();
			if (!(object instanceof X509CertificateHolder holder)) {
				throw new IllegalStateException("No PEM certificate in " + path);
			}
			return new JcaX509CertificateConverter().getCertificate(holder);
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Cannot read certificate " + path, ex);
		}
		catch (CertificateException ex) {
			throw new IllegalStateException("Invalid certificate in " + path, ex);
		}
	}

	/** Reads a PKCS#8 ({@code PRIVATE KEY}) or SEC1 ({@code EC PRIVATE KEY}) PEM key. */
	public static PrivateKey readPrivateKey(Path path) {
		try (Reader reader = Files.newBufferedReader(path); PEMParser parser = new PEMParser(reader)) {
			Object object = parser.readObject();
			JcaPEMKeyConverter converter = new JcaPEMKeyConverter();
			if (object instanceof PEMKeyPair pair) {
				return converter.getPrivateKey(pair.getPrivateKeyInfo());
			}
			if (object instanceof PrivateKeyInfo info) {
				return converter.getPrivateKey(info);
			}
			throw new IllegalStateException("No unencrypted PEM private key in " + path);
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Cannot read private key " + path, ex);
		}
	}

}
