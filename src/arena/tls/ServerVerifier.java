package arena.tls;

import java.io.IOException;

/** Decides whether the server on the other end is the one we asked for. */
public interface ServerVerifier {
    /**
     * Returns normally only if the server is accepted.
     *
     * @param host        the name we connected to
     * @param certificate the server's own certificate, DER
     * @param signed      what the server signed: both randoms and its ECDHE parameters
     * @param signature   its RSA PKCS#1 v1.5 SHA-256 signature over that
     */
    void verify(String host, byte[] certificate, byte[] signed, byte[] signature)
            throws IOException;
}
