package arena.desktop;

import arena.store.BlobStore;
import java.io.IOException;
import java.util.Map;
import java.util.TreeMap;

/** A BlobStore for tests, which can be told to fail. */
final class MemoryStore implements BlobStore {
    final Map<Integer, byte[]> entries = new TreeMap<Integer, byte[]>();
    private int last;
    boolean full;

    public synchronized int add(byte[] data) throws IOException {
        writable();
        entries.put(++last, data.clone());
        return last;
    }

    public synchronized void set(int id, byte[] data) throws IOException {
        writable();
        if (!entries.containsKey(id)) {
            throw new IOException("no entry " + id);
        }
        entries.put(id, data.clone());
    }

    public synchronized byte[] get(int id) throws IOException {
        byte[] data = entries.get(id);
        if (data == null) {
            throw new IOException("no entry " + id);
        }
        return data.clone();
    }

    public synchronized void delete(int id) {
        entries.remove(id);
    }

    public synchronized void deleteAll() {
        entries.clear();
        last = 0;
    }

    public synchronized int[] ids() {
        int[] ids = new int[entries.size()];
        int i = ids.length;
        // Backwards, as a record store promises no order.
        for (int id : entries.keySet()) {
            ids[--i] = id;
        }
        return ids;
    }

    private void writable() throws IOException {
        if (full) {
            throw new IOException("Not enough room on the phone");
        }
    }
}
