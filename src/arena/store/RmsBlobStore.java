package arena.store;

import java.io.IOException;
import javax.microedition.rms.InvalidRecordIDException;
import javax.microedition.rms.RecordEnumeration;
import javax.microedition.rms.RecordStore;
import javax.microedition.rms.RecordStoreException;
import javax.microedition.rms.RecordStoreFullException;

/**
 * A BlobStore in one record store. It is opened for each operation, so that
 * whatever was written is kept if the app is closed without warning.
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
        } finally {
            close(store);
        }
    }

    public synchronized byte[] get(int id) throws IOException {
        RecordStore store = null;
        try {
            store = RecordStore.openRecordStore(name, true);
            byte[] data = store.getRecord(id);
            return data == null ? new byte[0] : data;
        } catch (RecordStoreException e) {
            throw failure(e);
        } finally {
            close(store);
        }
    }

    public synchronized void delete(int id) throws IOException {
        RecordStore store = null;
        try {
            store = RecordStore.openRecordStore(name, true);
            store.deleteRecord(id);
        } catch (InvalidRecordIDException ignored) {
        } catch (RecordStoreException e) {
            throw failure(e);
        } finally {
            close(store);
        }
    }

    public synchronized int[] ids() throws IOException {
        RecordStore store = null;
        try {
            store = RecordStore.openRecordStore(name, true);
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

    private static IOException failure(RecordStoreException e) {
        return new IOException(e instanceof RecordStoreFullException
                ? "Not enough room on the phone" : "Storage error: " + e);
    }
}
