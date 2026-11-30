package arena.store;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/** The channels sent to lately. Never changes once made. */
public final class Recents {
    /** How many recently used channels head the picker. */
    public static final int KEPT = 8;

    private static final int VERSION = 1;
    private static final int MAX_LAST = 20;

    /** The channels of the last send. */
    public final long[] last;
    /** The channels used most recently, newest first. */
    public final long[] used;

    private Recents(long[] last, long[] used) {
        this.last = last;
        this.used = used;
    }

    public static Recents none() {
        return new Recents(new long[0], new long[0]);
    }

    /** What to remember after a send to these channels. */
    public Recents after(long[] channels) {
        long[] merged = new long[KEPT];
        int n = 0;
        for (int i = 0; i < channels.length && n < KEPT; i++) {
            n = append(merged, n, channels[i]);
        }
        for (int i = 0; i < used.length && n < KEPT; i++) {
            n = append(merged, n, used[i]);
        }
        long[] kept = new long[n];
        System.arraycopy(merged, 0, kept, 0, n);
        long[] copy = new long[channels.length];
        System.arraycopy(channels, 0, copy, 0, channels.length);
        return new Recents(copy, kept);
    }

    /** The same, with this channel counted as just used. The last send stays. */
    public Recents touched(long channel) {
        return new Recents(last, after(new long[] {channel}).used);
    }

    public byte[] encode() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(VERSION);
        write(out, last);
        write(out, used);
        out.close();
        return bytes.toByteArray();
    }

    /** What encode() stored, or none() if it is absent or unreadable. */
    public static Recents decode(byte[] data) {
        if (data != null) {
            try {
                DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
                if (in.readByte() == VERSION) {
                    return new Recents(read(in, MAX_LAST), read(in, KEPT));
                }
            } catch (IOException ignored) {
            }
        }
        return none();
    }

    private static int append(long[] ids, int n, long id) {
        for (int i = 0; i < n; i++) {
            if (ids[i] == id) {
                return n;
            }
        }
        ids[n] = id;
        return n + 1;
    }

    private static void write(DataOutputStream out, long[] ids) throws IOException {
        out.writeByte(ids.length);
        for (int i = 0; i < ids.length; i++) {
            out.writeLong(ids[i]);
        }
    }

    private static long[] read(DataInputStream in, int most) throws IOException {
        int count = in.readByte();
        if (count < 0 || count > most) {
            throw new IOException("Bad count");
        }
        long[] ids = new long[count];
        for (int i = 0; i < count; i++) {
            ids[i] = in.readLong();
        }
        return ids;
    }
}
