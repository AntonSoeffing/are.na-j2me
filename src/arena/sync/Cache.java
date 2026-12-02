package arena.sync;

import arena.media.ByteCache;
import arena.store.DiskCache;

/**
 * What has been fetched lately: pictures and pages of channels. Held in memory
 * and, if there is a disk cache, from run to run.
 */
public final class Cache {
    private final ByteCache memory;
    private final DiskCache disk;

    /** @param disk may be null */
    public Cache(int memory, DiskCache disk) {
        this.memory = new ByteCache(memory);
        this.disk = disk;
    }

    /** What is kept under this key, or null. */
    public byte[] get(String key) {
        byte[] data = memory.get(key);
        if (data == null && disk != null) {
            data = disk.get(key);
            if (data != null) {
                memory.put(key, data);
            }
        }
        return data;
    }

    public void put(String key, byte[] data) {
        memory.remove(key);
        memory.put(key, data);
        if (disk != null) {
            disk.put(key, data);
        }
    }

    /** Forgets all whose keys begin so. */
    public void removeAll(String start) {
        memory.removeAll(start);
        if (disk != null) {
            disk.removeAll(start);
        }
    }

    /** The most to be kept from run to run; call trim() to drop what is over. */
    public void setLimit(int bytes) {
        if (disk != null) {
            disk.setLimit(bytes);
        }
    }

    /** Not on the user interface's thread: the free room is measured. */
    public void trim() {
        if (disk != null) {
            disk.trim();
        }
    }

    /** Gives up what is held in memory; what is kept from run to run stays. */
    public void releaseMemory() {
        memory.clear();
    }

    public void clear() {
        memory.clear();
        if (disk != null) {
            disk.clear();
        }
    }

    /** Saves what should outlive this run. */
    public void flush() {
        if (disk != null) {
            disk.flush();
        }
    }

    /** Bytes kept from run to run. */
    public int stored() {
        return disk == null ? 0 : disk.used();
    }
}
