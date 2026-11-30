package arena.tls;

/**
 * The most recently used fingerprints, and their form for storage. Anyone who
 * can write the stored form can make the app accept a certificate, so keep it
 * where only the app can.
 */
public final class CertificateCache implements VerifiedCache {
    private static final int SIZE = 8;
    private static final int LENGTH = 32;
    private static final byte VERSION = 1;

    /* Most recently used first. */
    private final byte[][] entries = new byte[SIZE][];
    private int count;
    private boolean changed;

    public synchronized boolean contains(byte[] fingerprint) {
        int at = indexOf(fingerprint);
        if (at < 0) {
            return false;
        }
        toFront(entries[at], at);
        return true;
    }

    public synchronized void add(byte[] fingerprint) {
        if (fingerprint.length != LENGTH || indexOf(fingerprint) >= 0) {
            return;
        }
        byte[] copy = new byte[LENGTH];
        System.arraycopy(fingerprint, 0, copy, 0, LENGTH);
        if (count < SIZE) {
            count++;
        }
        toFront(copy, count - 1);
        changed = true;
    }

    /** Whether add() has stored something new since the last save() or restore(). */
    public synchronized boolean isChanged() {
        return changed;
    }

    public synchronized byte[] save() {
        byte[] saved = new byte[1 + count * LENGTH];
        saved[0] = VERSION;
        for (int i = 0; i < count; i++) {
            System.arraycopy(entries[i], 0, saved, 1 + i * LENGTH, LENGTH);
        }
        changed = false;
        return saved;
    }

    /** Replaces the contents with a value from save(). Anything else empties it. */
    public synchronized void restore(byte[] saved) {
        count = 0;
        changed = false;
        if (saved == null || saved.length < 1 || saved[0] != VERSION
                || (saved.length - 1) % LENGTH != 0 || (saved.length - 1) / LENGTH > SIZE) {
            return;
        }
        count = (saved.length - 1) / LENGTH;
        for (int i = 0; i < count; i++) {
            entries[i] = new byte[LENGTH];
            System.arraycopy(saved, 1 + i * LENGTH, entries[i], 0, LENGTH);
        }
    }

    private int indexOf(byte[] fingerprint) {
        for (int i = 0; i < count; i++) {
            int j = 0;
            while (j < LENGTH && j < fingerprint.length && entries[i][j] == fingerprint[j]) {
                j++;
            }
            if (j == LENGTH && fingerprint.length == LENGTH) {
                return i;
            }
        }
        return -1;
    }

    /* Moves the entries before position "from" down by one and puts e first. */
    private void toFront(byte[] e, int from) {
        System.arraycopy(entries, 0, entries, 1, from);
        entries[0] = e;
    }
}
