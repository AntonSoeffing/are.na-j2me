package arena.tls;

import java.io.IOException;

/**
 * Accepts a server if its certificate names the host, is within its validity
 * dates, is signed by one of a fixed set of issuers, and its key signed this
 * handshake. Revocation is not checked.
 *
 * With a VerifiedCache, the issuer's signature on a certificate is checked once
 * and remembered. Everything else is checked on every connection.
 */
public final class PinnedVerifier implements ServerVerifier {
    /* Allows for a phone clock that is slightly behind. */
    private static final long CLOCK_SLACK = 24L * 60 * 60 * 1000;
    private static final int MIN_KEY_BYTES = 256;

    private final String[][] pins;
    private final VerifiedCache cache;

    public PinnedVerifier() {
        this(Pins.ALL, null);
    }

    /** @param pins entries of {name, subject, modulus, exponent}, the last three in hex */
    public PinnedVerifier(String[][] pins) {
        this(pins, null);
    }

    /** A verifier for the built-in issuers that remembers what it has checked. */
    public PinnedVerifier(VerifiedCache cache) {
        this(Pins.ALL, cache);
    }

    /** @param cache may be null */
    public PinnedVerifier(String[][] pins, VerifiedCache cache) {
        this.pins = pins;
        this.cache = cache;
    }

    public void verify(String host, byte[] certificate, byte[] signed, byte[] signature)
            throws IOException {
        X509 leaf = X509.parse(certificate);

        long now = System.currentTimeMillis();
        if (now < leaf.notBefore - CLOCK_SLACK || now > leaf.notAfter) {
            throw new ServerCheckException(
                    "Certificate is not valid today. Check the phone's date.");
        }
        if (!leaf.matchesHost(host)) {
            throw new ServerCheckException("Certificate is not for " + host);
        }
        checkIssuer(leaf);
        if (leaf.modulus.length < MIN_KEY_BYTES) {
            throw new ServerCheckException("Server key is too short");
        }
        if (!RsaVerify.sha256(leaf.modulus, leaf.exponent, signature,
                signed, 0, signed.length)) {
            throw new ServerCheckException("Server did not sign this connection");
        }
    }

    private void checkIssuer(X509 leaf) throws IOException {
        boolean known = false;
        for (int i = 0; i < pins.length; i++) {
            if (leaf.issuedBy(hex(pins[i][1]))) {
                known = true;
                byte[] modulus = hex(pins[i][2]);
                byte[] exponent = hex(pins[i][3]);
                byte[] fingerprint = null;
                if (cache != null) {
                    fingerprint = fingerprint(leaf.der, modulus, exponent);
                    if (cache.contains(fingerprint)) {
                        return;
                    }
                }
                if (RsaVerify.sha256(modulus, exponent, leaf.signature,
                        leaf.der, leaf.signedOffset, leaf.signedLength)) {
                    if (cache != null) {
                        cache.add(fingerprint);
                    }
                    return;
                }
            }
        }
        throw new ServerCheckException(known
                ? "Certificate signature is wrong"
                : "Certificate issuer is not trusted");
    }

    /*
     * Covers the issuer's key as well as the certificate, so an entry stops
     * counting if that issuer is no longer trusted.
     */
    private static byte[] fingerprint(byte[] certificate, byte[] modulus, byte[] exponent) {
        SHA256 sha = new SHA256();
        sha.update(certificate, 0, certificate.length);
        sha.update(modulus, 0, modulus.length);
        sha.update(exponent, 0, exponent.length);
        byte[] digest = new byte[32];
        sha.digest(digest, 0);
        return digest;
    }

    private static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) ((Character.digit(s.charAt(2 * i), 16) << 4)
                    | Character.digit(s.charAt(2 * i + 1), 16));
        }
        return b;
    }
}
