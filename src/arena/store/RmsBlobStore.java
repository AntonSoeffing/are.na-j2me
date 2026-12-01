package arena.store;

import java.io.IOException;
import javax.microedition.rms.InvalidRecordIDException;
import javax.microedition.rms.RecordEnumeration;
import javax.microedition.rms.RecordStore;
import javax.microedition.rms.RecordStoreException;
import javax.microedition.rms.RecordStoreFullException;
import javax.microedition.rms.RecordStoreNotFoundException;

/**
 * A BlobStore in one record store. It is opened for each operation, so that
 * whatever was written is kept if the app is closed without warning. Every
 * failure comes as an IOException, also what the phone's storage throws besides
 * its own exceptions when there is no room.
 */
public final class RmsBlobStore implements BlobStore {
    private final String name;

    public RmsBlobStore(String name) {
        this.name = name;
    }

    public synchronized int add(byte[] data) throws IOException {
        RecordStore store = null;
        try {
            store = RecordStore.openRecordStore(name, true);
            return store.addRecord(data, 0, data.length);
        } catch (RecordStoreException e) {
            throw failure(e);
        } catch (RuntimeException e) {
            throw failure(e);
        } finally {
            close(store);
        }
    }

    public synchronized void set(int id, byte[] data) throws IOException {
        RecordStore store = null;
        try {
            store = RecordStore.openRecordStore(name, true);
            store.setRecord(id, data, 0, data.length);
        } catch (RecordStoreException e) {
            throw failure(e);
        } catch (RuntimeException e) {
            throw failure(e);
        } finally {
            close(store);
        }
    }

    public synchronized byte[] get(int id) throws IOException {
        RecordStore store = null;
        try {
            store = RecordStore.openRecordStore(name, false);
            byte[] data = store.getRecord(id);
            return data == null ? new byte[0] : data;
        } catch (RecordStoreException e) {
            throw failure(e);
        } catch (RuntimeException e) {
            throw failure(e);
        } finally {
            close(store);
        }
    }

    public synchronized void delete(int id) throws IOException {
        RecordStore store = null;
        try {
            store = RecordStore.openRecordStore(name, false);
            store.deleteRecord(id);
        } catch (RecordStoreNotFoundException ignored) {
        } catch (InvalidRecordIDException ignored) {
        } catch (RecordStoreException e) {
            throw failure(e);
        } catch (RuntimeException e) {
            throw failure(e);
        } finally {
            close(store);
        }
    }

    /** Bytes that could still be added. */
    public synchronized int room() throws IOException {
        RecordStore store = null;
        try {
            store = RecordStore.openRecordStore(name, true);
            return store.getSizeAvailable();
        } catch (RecordStoreException e) {
            throw failure(e);
        } catch (RuntimeException e) {
            throw failure(e);
        } finally {
            close(store);
        }
    }

    public synchronized void deleteAll() throws IOException {
        try {
            RecordStore.deleteRecordStore(name);
        } catch (RecordStoreNotFoundException ignored) {
        } catch (RecordStoreException e) {
            throw failure(e);
        } catch (RuntimeException e) {
            throw failure(e);
        }
    }

    public synchronized int[] ids() throws IOException {
        RecordStore store = null;
        try {
            try {
                store = RecordStore.openRecordStore(name, false);
            } catch (RecordStoreNotFoundException e) {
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
        } catch (RecordStoreException e) {
            throw failure(e);
        } catch (RuntimeException e) {
            throw failure(e);
        } finally {
            close(store);
        }
    }

    private static void close(RecordStore store) {
        if (store != null) {
            try {
                store.closeRecordStore();
            } catch (RecordStoreException ignored) {
            }
        }
    }

    private IOException failure(Exception e) {
        return new IOException(e instanceof RecordStoreFullException
                ? "Not enough room on the phone. Delete some files to make space."
                : "Storage error in " + name + ": " + e);
    }
}
