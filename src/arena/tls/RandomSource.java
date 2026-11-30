package arena.tls;

/**
 * Source of the ClientHello random and the X25519 private key. The latter
 * protects everything sent on the connection, so it must be unpredictable.
 */
public interface RandomSource {
    void nextBytes(byte[] out, int off, int len);
}
