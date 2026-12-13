package arena.store;

import javax.microedition.rms.RecordEnumeration;
import javax.microedition.rms.RecordStore;
import javax.microedition.rms.RecordStoreException;
import javax.microedition.rms.RecordStoreFullException;
import javax.microedition.rms.RecordStoreNotFoundException;

/**
 * One value per RMS record store. Every failure comes as a RecordStoreException,
 * also what the phone's storage throws besides those when there is no room.
 * The value is whichever record is there, not the one numbered 1: a write that
 * failed for want of room can leave the numbers moved on.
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
                int id = newest(store);
                return id == 0 ? null : store.getRecord(id);
            } finally {
                store.closeRecordStore();
            }
        } catch (RuntimeException e) {
            throw failure(name, e);
        }
    }

    /**
     * Keeps the value in place of any other. A store that cannot take it for a
     * reason other than being full is deleted and made again, which loses nothing
     * as the whole value is at hand; a full one is left as it is.
     */
    public static synchronized void write(String name, byte[] value) throws RecordStoreException {
        try {
            set(name, value);
        } catch (RecordStoreFullException e) {
            throw e;
        } catch (RecordStoreException e) {
            rebuild(name, value, e);
        } catch (RuntimeException e) {
            rebuild(name, value, e);
        }
    }

    /*
     * The new value is added and the old ones deleted after, not written over: when
     * the phone is full a failed overwrite can leave the record unreadable, while a
     * failed add leaves what is there as it was.
     */
    private static void set(String name, byte[] value) throws RecordStoreException {
        RecordStore store = RecordStore.openRecordStore(name, true);
        try {
            int[] old = ids(store);
            store.addRecord(value, 0, value.length);
            for (int i = 0; i < old.length; i++) {
                try {
                    store.deleteRecord(old[i]);
                } catch (RecordStoreException ignored) {
                    // The highest number is the one read, so this one is only in the way.
                } catch (RuntimeException ignored) {
                }
            }
        } finally {
            store.closeRecordStore();
        }
    }

    /* The first failure is what is told, also if making the store again fails too. */
    private static void rebuild(String name, byte[] value, Exception first)
            throws RecordStoreException {
        try {
            try {
                RecordStore.deleteRecordStore(name);
            } catch (RecordStoreNotFoundException ignored) {
            }
            RecordStore store = RecordStore.openRecordStore(name, true);
            try {
                store.addRecord(value, 0, value.length);
            } finally {
                store.closeRecordStore();
            }
        } catch (RecordStoreFullException e) {
            throw new RecordStoreFullException("in " + name + ": " + first + ", then " + e);
        } catch (RecordStoreException e) {
            throw new RecordStoreException("in " + name + ": " + first + ", then " + e);
        } catch (RuntimeException e) {
            throw new RecordStoreException("in " + name + ": " + first + ", then " + e);
        }
    }

    /* The record numbers in use. */
    private static int[] ids(RecordStore store) throws RecordStoreException {
        if (store.getNumRecords() == 0) {
            return new int[0];
        }
        RecordEnumeration records = store.enumerateRecords(null, null, false);
        try {
            int[] ids = new int[records.numRecords()];
            for (int i = 0; i < ids.length; i++) {
                ids[i] = records.nextRecordId();
            }
            return ids;
        } finally {
            records.destroy();
        }
    }

    /* The highest record number, or 0 if there is none. */
    private static int newest(RecordStore store) throws RecordStoreException {
        int[] ids = ids(store);
        int newest = 0;
        for (int i = 0; i < ids.length; i++) {
            newest = Math.max(newest, ids[i]);
        }
        return newest;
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
