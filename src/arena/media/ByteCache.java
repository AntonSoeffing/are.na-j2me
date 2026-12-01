package arena.media;

import java.util.Hashtable;
import java.util.Vector;

/**
 * Files lately fetched, by their address, up to a total size. The one unused
 * longest goes first. Safe to use from several threads.
 */
public final class ByteCache {
    private final int limit;
    private final Hashtable files = new Hashtable();
    /* The addresses, the one unused longest first. */
    private final Vector order = new Vector();
    private int size;

    public ByteCache(int limit) {
        this.limit = limit;
    }

    /** The file, or null if it is not here. */
    public synchronized byte[] get(String url) {
        byte[] file = (byte[]) files.get(url);
        if (file != null) {
            order.removeElement(url);
            order.addElement(url);
        }
        return file;
    }

    /** Keeps a file, unless it would take more than a quarter of the room. */
    public synchronized void put(String url, byte[] file) {
        if (file.length > limit / 4 || files.containsKey(url)) {
            return;
        }
        while (size + file.length > limit) {
            remove((String) order.elementAt(0));
        }
        files.put(url, file);
        order.addElement(url);
        size += file.length;
    }

    public synchronized void remove(String url) {
        byte[] file = (byte[]) files.remove(url);
        if (file != null) {
            order.removeElement(url);
            size -= file.length;
        }
    }

    /** Forgets all whose addresses begin so. */
    public synchronized void removeAll(String start) {
        for (int i = order.size() - 1; i >= 0; i--) {
            String url = (String) order.elementAt(i);
            if (url.startsWith(start)) {
                remove(url);
            }
        }
    }

    public synchronized void clear() {
        files.clear();
        order.removeAllElements();
        size = 0;
    }
}
