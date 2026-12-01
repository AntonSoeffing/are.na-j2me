package arena.store;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Hashtable;
import java.util.Vector;

/**
 * Things fetched from Are.na, kept from run to run, up to a limit that can be
 * set. Whatever the limit, RESERVE bytes of the phone's memory are left free,
 * so that captures find room: the cache shrinks as the phone fills up. The one
 * unused longest goes first. Nothing here is needed: whatever fails is simply
 * not cached. Safe to use from several threads.
 *
 * Each thing is one entry of a store; a second store holds one list saying which
 * is which. An exit between the two writes leaves entries that the next start
 * clears away.
 */
public final class DiskCache {
    /** The limit until another is set. */
    public static final int USUAL = 1024 * 1024;
    /** Left free for photos, recordings and the rest of the phone. */
    public static final int RESERVE = 2 * 1024 * 1024;
    /* The free room is measured again after this long. */
    private static final long MEASURED = 30000;
    /* One thing may take this much at most. */
    private static final int LARGEST = 256 * 1024;
    /* The list is written after this many additions, and by flush(). */
    private static final int UNWRITTEN = 8;
    private static final int VERSION = 1;

    /** How much room is left. Not asked on the user interface's thread. */
    public interface Room {
        /** Bytes free in the phone's memory, or -1 if that cannot be told. */
        long free();

        /** Bytes the record store says it could still take. */
        int store() throws IOException;
    }

    private final BlobStore things;
    private final BlobStore list;
    private final Room room;

    /* Slot objects by key, and the keys with the one unused longest first. */
    private final Hashtable slots = new Hashtable();
    private final Vector order = new Vector();
    private int used;
    private int listEntry;
    private boolean loaded;
    private int limit = USUAL;
    /* The free room as measured, what was cached then, and when that was. */
    private long free;
    private int usedThen;
    private long measured;
    /* Changes the stored list does not show, and additions among them. */
    private boolean changed;
    private int added;

    public DiskCache(BlobStore things, BlobStore list, Room room) {
        this.things = things;
        this.list = list;
        this.room = room;
    }

    /** The thing kept under this key, or null. */
    public synchronized byte[] get(String key) {
        load();
        Slot slot = (Slot) slots.get(key);
        if (slot == null) {
            return null;
        }
        try {
            byte[] data = things.get(slot.entry);
            if (data.length == slot.size) {
                if (!key.equals(order.lastElement())) {
                    order.removeElement(key);
                    order.addElement(key);
                    changed = true;
                }
                return data;
            }
        } catch (IOException ignored) {
        }
        remove(key);
        return null;
    }

    /** Keeps a thing, if there is room for it, in place of any with this key. */
    public synchronized void put(String key, byte[] data) {
        load();
        remove(key);
        if (data.length > LARGEST) {
            return;
        }
        try {
            int budget = budget();
            if (data.length > budget) {
                shrink(budget);
                return;
            }
            shrink(budget - data.length);
            Slot slot = new Slot(things.add(data), data.length);
            slots.put(key, slot);
            order.addElement(key);
            used += slot.size;
            changed = true;
            if (++added >= UNWRITTEN) {
                flush();
            }
        } catch (IOException ignored) {
        }
    }

    /** The most that may be kept from now on; 0 keeps nothing. */
    public synchronized void setLimit(int bytes) {
        limit = bytes;
    }

    /** Drops what is over the limit or in the way of the room to be left. */
    public synchronized void trim() {
        load();
        try {
            int budget = budget();
            if (budget <= 0) {
                clear();
            } else {
                shrink(budget);
                flush();
            }
        } catch (IOException ignored) {
        }
    }

    /* How much may be kept just now. */
    private int budget() throws IOException {
        if (limit <= 0) {
            return 0;
        }
        long now = System.currentTimeMillis();
        if (measured == 0 || now - measured >= MEASURED || now < measured) {
            free = room.free();
            usedThen = used;
            measured = now;
        }
        // The cache's own bytes are free room as far as it is concerned.
        long most = limit;
        if (free >= 0) {
            most = Math.min(most, free + usedThen - RESERVE);
        }
        // A record store may have less room than the memory it is in.
        most = Math.min(most, ((long) used + room.store()) / 2);
        return (int) Math.max(most, 0);
    }

    private void shrink(int to) {
        while (used > to && order.size() > 0) {
            remove((String) order.elementAt(0));
        }
    }

    public synchronized void remove(String key) {
        load();
        Slot slot = (Slot) slots.remove(key);
        if (slot == null) {
            return;
        }
        order.removeElement(key);
        used -= slot.size;
        changed = true;
        try {
            things.delete(slot.entry);
        } catch (IOException ignored) {
        }
    }

    /** Removes all whose keys begin so. */
    public synchronized void removeAll(String start) {
        load();
        for (int i = order.size() - 1; i >= 0; i--) {
            String key = (String) order.elementAt(i);
            if (key.startsWith(start)) {
                remove(key);
            }
        }
    }

    /** Empties the cache and gives its room back to the phone. */
    public synchronized void clear() {
        loaded = true;
        slots.clear();
        order.removeAllElements();
        used = 0;
        usedThen = 0;
        measured = 0;
        listEntry = 0;
        changed = false;
        added = 0;
        try {
            // The stores themselves: deleted records may keep their room.
            things.deleteAll();
            list.deleteAll();
        } catch (IOException ignored) {
        }
    }

    /** Bytes taken up. */
    public synchronized int used() {
        load();
        return used;
    }

    /** Writes the list if it has changed. */
    public synchronized void flush() {
        if (!loaded || !changed) {
            return;
        }
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte(VERSION);
            out.writeInt(order.size());
            for (int i = 0; i < order.size(); i++) {
                String key = (String) order.elementAt(i);
                Slot slot = (Slot) slots.get(key);
                out.writeUTF(key);
                out.writeInt(slot.entry);
                out.writeInt(slot.size);
            }
            out.close();
            if (listEntry == 0) {
                listEntry = list.add(bytes.toByteArray());
            } else {
                list.set(listEntry, bytes.toByteArray());
            }
            changed = false;
            added = 0;
        } catch (IOException ignored) {
        }
    }

    /* Reads the list once, and clears away what it does not name. */
    private void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        Hashtable present = new Hashtable();
        try {
            int[] ids = things.ids();
            for (int i = 0; i < ids.length; i++) {
                present.put(new Integer(ids[i]), Boolean.TRUE);
            }
            int[] lists = list.ids();
            if (lists.length > 0) {
                listEntry = lists[0];
                read(list.get(listEntry), present);
            }
        } catch (IOException e) {
            // Whatever was read so far is good.
            changed = true;
        }
        for (java.util.Enumeration e = present.keys(); e.hasMoreElements();) {
            try {
                things.delete(((Integer) e.nextElement()).intValue());
            } catch (IOException ignored) {
            }
        }
    }

    /* Takes over the listed things that are there, striking them off. */
    private void read(byte[] data, Hashtable present) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
        if (in.readByte() != VERSION) {
            changed = true;
            return;
        }
        for (int count = in.readInt(); count > 0; count--) {
            String key = in.readUTF();
            Slot slot = new Slot(in.readInt(), in.readInt());
            if (present.remove(new Integer(slot.entry)) != null && !slots.containsKey(key)) {
                slots.put(key, slot);
                order.addElement(key);
                used += slot.size;
            } else {
                changed = true;
            }
        }
    }

    private static final class Slot {
        final int entry;
        final int size;

        Slot(int entry, int size) {
            this.entry = entry;
            this.size = size;
        }
    }
}
