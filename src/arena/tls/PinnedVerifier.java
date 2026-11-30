package arena.tls;

import java.io.IOException;

/**
 * Accepts a server if its certificate names the host, is within its validity
 * dates, is signed by one of a fixed set of issuers, and its key signed this
 * handshake. Revocation is not checked.
 */
public final class PinnedVerifier implements ServerVerifier {
    /* Allows for a phone clock that is slightly behind. */
    private static final long CLOCK_SLACK = 24L * 60 * 60 * 1000;
    private static final int MIN_KEY_BYTES = 256;

    private final String[][] pins;

    public PinnedVerifier() {
        this(Pins.ALL);
    }

    /** @param pins entries of {name, subject, modulus, exponent}, the last three in hex */
    public PinnedVerifier(String[][] pins) {
        this.pins = pins;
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
                if (RsaVerify.sha256(hex(pins[i][2]), hex(pins[i][3]), leaf.signature,
                        leaf.der, leaf.signedOffset, leaf.signedLength)) {
                    return;
                }
            }
        }
        throw new ServerCheckException(known
                ? "Certificate signature is wrong"
                : "Certificate issuer is not trusted");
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
