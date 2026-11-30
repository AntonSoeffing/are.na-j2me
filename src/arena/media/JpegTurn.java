package arena.media;

import arena.net.RequestBody;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * A JPEG file turned without touching its picture: only what it says about its
 * orientation is changed, or added, as it is read. Are.na and browsers show the
 * picture accordingly.
 */
public final class JpegTurn {
    private static final int APP0 = 0xe0;
    private static final int APP1 = 0xe1;
    private static final int APP15 = 0xef;
    private static final int COMMENT = 0xfe;
    /* The longest content a segment can have. */
    private static final int LONGEST = 65533;
    /* No more than this is held in memory while looking for the Exif segment. */
    private static final int MOST = 200000;

    private JpegTurn() {
    }

    /**
     * @param quarters how far to turn the picture clockwise
     * @return the file turned, read anew for every try, or null if it is not a
     *         JPEG that can be turned
     */
    public static RequestBody turned(final RequestBody file, int quarters) throws IOException {
        if ((quarters & 3) == 0) {
            return file;
        }
        final byte[] head;
        // How much of the file the new head stands for.
        int replaced = 0;
        InputStream in = file.open();
        try {
            if (in.read() != 0xff || in.read() != 0xd8) {
                return null;
            }
            // Everything read so far, as it is in the file.
            ByteArrayOutputStream before = new ByteArrayOutputStream();
            before.write(0xff);
            before.write(0xd8);
            // Where a new segment would go: after the JFIF ones, which come first.
            int place = 2;
            boolean leading = true;
            byte[] made = null;
            // Only segments of these kinds can come before an Exif segment.
            while (before.size() < MOST && in.read() == 0xff) {
                int marker = in.read();
                // Fill bytes are kept, so that what is held matches the file.
                while (marker == 0xff) {
                    before.write(0xff);
                    marker = in.read();
                }
                if ((marker < APP0 || marker > APP15) && marker != COMMENT) {
                    break;
                }
                int high = in.read();
                int low = in.read();
                int length = (high << 8 | low) - 2;
                if (low < 0 || length < 0) {
                    return null;
                }
                byte[] segment = new byte[length];
                if (!Exif.fill(in, segment)) {
                    return null;
                }
                if (marker == APP1 && Exif.isExif(segment)) {
                    byte[] changed = change(segment, quarters);
                    if (changed == null) {
                        return null;
                    }
                    replaced = before.size() + 4 + length;
                    segment(before, APP1, changed);
                    made = before.toByteArray();
                    break;
                }
                segment(before, marker, segment);
                leading &= marker == APP0;
                if (leading) {
                    place = before.size();
                }
            }
            if (made == null) {
                byte[] start = before.toByteArray();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                out.write(start, 0, place);
                segment(out, APP1, fresh(Exif.turned(1, quarters)));
                made = out.toByteArray();
                replaced = place;
            }
            head = made;
        } finally {
            in.close();
        }
        final int skipped = replaced;
        final int length = file.length() - skipped + head.length;
        return new RequestBody() {
            public int length() {
                return length;
            }

            public InputStream open() throws IOException {
                InputStream rest = file.open();
                boolean ready = false;
                try {
                    Exif.skip(rest, skipped);
                    ready = true;
                } finally {
                    if (!ready) {
                        rest.close();
                    }
                }
                return new Joined(head, rest);
            }
        };
    }

    private static void segment(ByteArrayOutputStream out, int marker, byte[] content) {
        out.write(0xff);
        out.write(marker);
        out.write((content.length + 2) >> 8);
        out.write(content.length + 2);
        out.write(content, 0, content.length);
    }

    /* An Exif segment that says the orientation and nothing else. */
    private static byte[] fresh(int orientation) {
        return new byte[] {'E', 'x', 'i', 'f', 0, 0, 'M', 'M', 0, 42, 0, 0, 0, 8,
            0, 1, 1, 0x12, 0, 3, 0, 0, 0, 1, 0, (byte) orientation, 0, 0, 0, 0, 0, 0};
    }

    /*
     * The segment with its orientation turned, or null if it cannot be. Nothing
     * already in it moves, as parts of it point at one another by position.
     */
    private static byte[] change(byte[] data, int quarters) {
        int tiff = Exif.TIFF;
        boolean little = data[tiff] == 'I';
        if (!little && data[tiff] != 'M') {
            return null;
        }
        try {
            int directory = Exif.number(data, tiff + 4, 4, little);
            int count = Exif.number(data, tiff + directory, 2, little);
            int entries = tiff + directory + 2;
            int next = Exif.number(data, entries + 12 * count, 4, little);
            if (directory < 8) {
                return null;
            }
            for (int i = 0; i < count; i++) {
                int entry = entries + 12 * i;
                if (Exif.number(data, entry, 2, little) != Exif.ORIENTATION) {
                    continue;
                }
                int type = Exif.number(data, entry + 2, 2, little);
                if (type != Exif.SHORT && type != Exif.LONG) {
                    return null;
                }
                int width = type == Exif.SHORT ? 2 : 4;
                byte[] out = copy(data, data.length);
                int old = Exif.number(data, entry + 8, width, little);
                put(out, entry + 8, width, Exif.turned(old, quarters), little);
                return out;
            }
            // There is no entry to change, so the directory is written again, one
            // entry longer, at the end. It has to start on an even position.
            int moved = (data.length - tiff + 1) & ~1;
            int length = tiff + moved + 2 + 12 * (count + 1) + 4;
            if (length > LONGEST) {
                return null;
            }
            byte[] out = copy(data, length);
            put(out, tiff + 4, 4, moved, little);
            put(out, tiff + moved, 2, count + 1, little);
            // Entries stay in the order of their tags.
            int below = 0;
            while (below < count
                    && Exif.number(data, entries + 12 * below, 2, little) < Exif.ORIENTATION) {
                below++;
            }
            int at = tiff + moved + 2;
            System.arraycopy(data, entries, out, at, 12 * below);
            at += 12 * below;
            put(out, at, 2, Exif.ORIENTATION, little);
            put(out, at + 2, 2, Exif.SHORT, little);
            put(out, at + 4, 4, 1, little);
            put(out, at + 8, 2, Exif.turned(1, quarters), little);
            at += 12;
            System.arraycopy(data, entries + 12 * below, out, at, 12 * (count - below));
            put(out, at + 12 * (count - below), 4, next, little);
            return out;
        } catch (IndexOutOfBoundsException e) {
            return null;
        }
    }

    private static byte[] copy(byte[] data, int length) {
        byte[] out = new byte[length];
        System.arraycopy(data, 0, out, 0, data.length);
        return out;
    }

    private static void put(byte[] data, int at, int bytes, int value, boolean little) {
        for (int i = 0; i < bytes; i++) {
            data[at + (little ? i : bytes - 1 - i)] = (byte) (value >> (8 * i));
        }
    }

    /* Some bytes, then the rest of a stream. */
    private static final class Joined extends InputStream {
        private final byte[] head;
        private final InputStream rest;
        private int at;

        Joined(byte[] head, InputStream rest) {
            this.head = head;
            this.rest = rest;
        }

        public int read() throws IOException {
            return at < head.length ? head[at++] & 255 : rest.read();
        }

        public int read(byte[] b, int off, int len) throws IOException {
            if (at >= head.length) {
                return rest.read(b, off, len);
            }
            int n = Math.min(len, head.length - at);
            System.arraycopy(head, at, b, off, n);
            at += n;
            return n;
        }

        public void close() throws IOException {
            rest.close();
        }
    }
}
