package arena.store;

import arena.tls.RandomSource;
import arena.tls.SHA256;

/**
 * SHA-256 pool behind the TLS keys. It is fed by timing jitter at start-up,
 * by key presses, and by a seed that SeedStore carries from run to run.
 * Output is SHA-256(state, counter); the state advances after every request.
 *
 * Timing jitter alone is not trusted with the access token: isReady() stays
 * false until enough key presses have gone into the pool, in this run or an
 * earlier one.
 */
public final class Entropy implements RandomSource {
    /** Key presses needed before the pool is considered unpredictable. */
    public static final int KEYS_NEEDED = 32;

    private static final int SAVED_BYTES = 36;

    private final byte[] state = new byte[32];
    private final byte[] block = new byte[32];
    private final SHA256 sha = new SHA256();
    private long counter;
    private long lastKeyTime;
    private int keys;

    public Entropy() {
        gather();
    }

    /** Mixes an event into the pool. */
    public synchronized void add(long value) {
        sha.reset();
        sha.update(state, 0, 32);
        update(value);
        update(System.currentTimeMillis());
        sha.digest(state, 0);
    }

    /** Feed every key press here. Presses in the same millisecond count once. */
    public synchronized void keyPressed(int code) {
        long now = System.currentTimeMillis();
        add(code);
        add(Runtime.getRuntime().freeMemory());
        if (now != lastKeyTime && keys < KEYS_NEEDED) {
            keys++;
        }
        lastKeyTime = now;
    }

    public synchronized int keyCount() {
        return keys;
    }

    public synchronized boolean isReady() {
        return keys >= KEYS_NEEDED;
    }

    public synchronized void nextBytes(byte[] out, int off, int len) {
        add(Runtime.getRuntime().freeMemory());
        while (len > 0) {
            sha.reset();
            sha.update(state, 0, 32);
            update(++counter);
            sha.digest(block, 0);
            int n = len < 32 ? len : 32;
            System.arraycopy(block, 0, out, off, n);
            off += n;
            len -= n;
        }
        add(counter);
    }

    /** What to keep for the next run: a seed drawn from the pool, and the key count. */
    public synchronized byte[] save() {
        byte[] saved = new byte[SAVED_BYTES];
        nextBytes(saved, 0, 32);
        saved[35] = (byte) keys;
        return saved;
    }

    /** Mixes in a value from save(). Anything else is ignored. */
    public synchronized void restore(byte[] saved) {
        if (saved == null || saved.length != SAVED_BYTES) {
            return;
        }
        sha.reset();
        sha.update(state, 0, 32);
        sha.update(saved, 0, SAVED_BYTES);
        sha.digest(state, 0);
        int before = saved[35] & 255;
        if (before > keys) {
            keys = before < KEYS_NEEDED ? before : KEYS_NEEDED;
        }
    }

    /** Counts how much work fits into a few clock ticks, which varies run to run. */
    private void gather() {
        add(new Object().hashCode());
        add(Runtime.getRuntime().totalMemory());
        for (int tick = 0; tick < 24; tick++) {
            long start = System.currentTimeMillis();
            int spins = 0;
            while (System.currentTimeMillis() == start) {
                spins++;
                Thread.yield();
            }
            add(spins);
        }
    }

    private void update(long value) {
        for (int shift = 56; shift >= 0; shift -= 8) {
            sha.update((byte) (value >>> shift));
        }
    }
}
