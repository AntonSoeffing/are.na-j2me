package arena.tls;

/**
 * Remembers which certificates were found to carry a good issuer signature, so
 * that PinnedVerifier can skip that one check next time.
 */
public interface VerifiedCache {
    boolean contains(byte[] fingerprint);

    void add(byte[] fingerprint);
}
