package arena.store;

import java.io.IOException;

/** Numbered byte strings that survive exits: an RMS record store on the phone. */
public interface BlobStore {
    /** @return the new entry's number, above 0 and never used before */
    int add(byte[] data) throws IOException;

    void set(int id, byte[] data) throws IOException;

    byte[] get(int id) throws IOException;

    /** Does nothing if there is no such entry. */
    void delete(int id) throws IOException;

    /** The numbers in use, in any order. */
    int[] ids() throws IOException;
}
