package arena.store;

import javax.microedition.rms.RecordStore;
import javax.microedition.rms.RecordStoreException;
import javax.microedition.rms.RecordStoreNotFoundException;

/**
 * One value per RMS record store. Every failure comes as a RecordStoreException,
 * also what the phone's storage throws besides those when there is no room.
 */
public final class Records {
    private Records() {
    }

    /** The stored value, or null if there is none. */
    public static synchronized byte[] read(String name) throws RecordStoreException {
        try {
            RecordStore store;
            try {
                store = RecordStore.openRecordStore(name, false);
            } catch (RecordStoreNotFoundException e) {
                return null;
            }
            try {
                return store.getNumRecords() > 0 ? store.getRecord(1) : null;
            } finally {
                store.closeRecordStore();
            }
        } catch (RuntimeException e) {
            throw failure(name, e);
        }
    }

    public static synchronized void write(String name, byte[] value) throws RecordStoreException {
        try {
            RecordStore store = RecordStore.openRecordStore(name, true);
            try {
                if (store.getNumRecords() > 0) {
                    store.setRecord(1, value, 0, value.length);
                } else {
                    store.addRecord(value, 0, value.length);
                }
            } finally {
                store.closeRecordStore();
            }
        } catch (RuntimeException e) {
            throw failure(name, e);
        }
    }

    public static synchronized void delete(String name) throws RecordStoreException {
        try {
            RecordStore.deleteRecordStore(name);
        } catch (RecordStoreNotFoundException ignored) {
        } catch (RuntimeException e) {
            throw failure(name, e);
        }
    }

    static RecordStoreException failure(String name, RuntimeException e) {
        return new RecordStoreException("in " + name + ": " + e);
    }
}
