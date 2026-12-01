package arena.store;

import javax.microedition.rms.RecordStore;
import javax.microedition.rms.RecordStoreException;

/** Keeps the Entropy seed in RMS between runs. */
public final class SeedStore {
    private static final String NAME = "entropy";

    private SeedStore() {
    }

    /**
     * Mixes the stored seed into the pool and at once replaces it, so that a
     * seed is not used twice even if the app is killed. Call at start-up.
     */
    public static void load(Entropy pool) throws RecordStoreException {
        try {
            RecordStore store = RecordStore.openRecordStore(NAME, true);
            try {
                if (store.getNumRecords() > 0) {
                    pool.restore(store.getRecord(1));
                }
                write(store, pool);
            } finally {
                store.closeRecordStore();
            }
        } catch (RuntimeException e) {
            throw Records.failure(NAME, e);
        }
    }

    /** Stores what has been collected since load(). Call before exiting. */
    public static void save(Entropy pool) throws RecordStoreException {
        try {
            RecordStore store = RecordStore.openRecordStore(NAME, true);
            try {
                write(store, pool);
            } finally {
                store.closeRecordStore();
            }
        } catch (RuntimeException e) {
            throw Records.failure(NAME, e);
        }
    }

    private static void write(RecordStore store, Entropy pool) throws RecordStoreException {
        byte[] saved = pool.save();
        if (store.getNumRecords() > 0) {
            store.setRecord(1, saved, 0, saved.length);
        } else {
            store.addRecord(saved, 0, saved.length);
        }
    }
}
