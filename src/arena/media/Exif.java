package arena.media;

import java.io.IOException;
import java.io.InputStream;

/**
 * What the start of a JPEG file says about its picture: how it is to be turned
 * for showing, and the small picture that cameras put inside. Showing that one
 * spares the phone from decoding millions of pixels, and from reading the whole
 * file.
 */
public final class Exif {
    private static final int APP1 = 0xe1;
    private static final int START_OF_SCAN = 0xda;
    private static final int END = 0xd9;
    private static final int OFFSET = 0x0201;
    private static final int LENGTH = 0x0202;
    static final int ORIENTATION = 0x0112;
    static final int SHORT = 3;
    static final int LONG = 4;
    /* "Exif" and two zero bytes come before the TIFF structure. */
    static final int TIFF = 6;
    /* What each orientation becomes when turned a quarter clockwise. */
    private static final int[] QUARTER = {6, 6, 7, 8, 5, 2, 3, 4, 1};

    /**
     * How the stored picture is to be shown, from 1 to 8 as Exif counts: 1 as it
     * is, 6, 3 and 8 turned clockwise by one, two and three quarters, the others
     * mirrored as well.
     */
    public final int orientation;
    /** A JPEG, stored the same way round as the picture, or null. */
    public final byte[] thumbnail;

    private Exif(int orientation, byte[] thumbnail) {
        this.orientation = orientation;
        this.thumbnail = thumbnail;
    }

    /** The orientation after turning a picture this many quarters clockwise. */
    public static int turned(int orientation, int quarters) {
        if (orientation < 1 || orientation > 8) {
            orientation = 1;
        }
        for (int i = quarters & 3; i > 0; i--) {
            orientation = QUARTER[orientation];
        }
        return orientation;
    }

    /**
     * Reads the start of the file only.
     *
     * @return never null; a file that says nothing is shown as it is
     */
    public static Exif read(InputStream in) throws IOException {
        Exif nothing = new Exif(1, null);
        if (in.read() != 0xff || in.read() != 0xd8) {
            return nothing;
        }
        while (true) {
            if (in.read() != 0xff) {
                return nothing;
            }
            int marker = in.read();
            while (marker == 0xff) {
                marker = in.read();
            }
            if (marker < 0 || marker == START_OF_SCAN || marker == END) {
                return nothing;
            }
            int high = in.read();
            int low = in.read();
            int length = (high << 8 | low) - 2;
            if (low < 0 || length < 0) {
                return nothing;
            }
            if (marker != APP1) {
                skip(in, length);
                continue;
            }
            byte[] segment = new byte[length];
            if (!fill(in, segment)) {
                return nothing;
            }
            // Other things use APP1 too, such as XMP.
            if (isExif(segment)) {
                return parse(segment);
            }
        }
    }

    /* Whether an APP1 segment holds Exif data. */
    static boolean isExif(byte[] segment) {
        return segment.length > TIFF + 8 && segment[0] == 'E' && segment[1] == 'x'
                && segment[2] == 'i' && segment[3] == 'f' && segment[4] == 0;
    }

    /* The first directory of the TIFF structure describes the picture, the second
     * the thumbnail. What cannot be understood counts as not there. */
    private static Exif parse(byte[] data) {
        int orientation = 1;
        byte[] thumbnail = null;
        boolean little = data[TIFF] == 'I';
        if (little || data[TIFF] == 'M') {
            try {
                int first = number(data, TIFF + 4, 4, little);
                int count = number(data, TIFF + first, 2, little);
                for (int i = 0; i < count; i++) {
                    int entry = TIFF + first + 2 + 12 * i;
                    if (number(data, entry, 2, little) == ORIENTATION) {
                        orientation = turned(value(data, entry, little), 0);
                    }
                }
                int second = number(data, TIFF + first + 2 + 12 * count, 4, little);
                if (second > 0) {
                    thumbnail = thumbnail(data, second, little);
                }
            } catch (IndexOutOfBoundsException e) {
                // A damaged file: what was read so far stands.
            }
        }
        return new Exif(orientation, thumbnail);
    }

    private static byte[] thumbnail(byte[] data, int directory, boolean little) {
        int count = number(data, TIFF + directory, 2, little);
        int offset = 0;
        int length = 0;
        for (int i = 0; i < count; i++) {
            int entry = TIFF + directory + 2 + 12 * i;
            int tag = number(data, entry, 2, little);
            if (tag == OFFSET) {
                offset = value(data, entry, little);
            } else if (tag == LENGTH) {
                length = value(data, entry, little);
            }
        }
        if (offset <= 0 || length < 4 || offset > data.length - TIFF
                || length > data.length - TIFF - offset
                || data[TIFF + offset] != (byte) 0xff
                || data[TIFF + offset + 1] != (byte) 0xd8) {
            return null;
        }
        byte[] thumbnail = new byte[length];
        System.arraycopy(data, TIFF + offset, thumbnail, 0, length);
        return thumbnail;
    }

    /* The single number an entry holds. */
    private static int value(byte[] data, int entry, boolean little) {
        int type = number(data, entry + 2, 2, little);
        return number(data, entry + 8, type == SHORT ? 2 : 4, little);
    }

    static int number(byte[] data, int at, int bytes, boolean little) {
        int value = 0;
        for (int i = 0; i < bytes; i++) {
            value = value << 8 | (data[at + (little ? bytes - 1 - i : i)] & 255);
        }
        return value;
    }

    /* Whether the whole array could be read. */
    static boolean fill(InputStream in, byte[] into) throws IOException {
        int done = 0;
        while (done < into.length) {
            int n = in.read(into, done, into.length - done);
            if (n < 0) {
                return false;
            }
            done += n;
        }
        return true;
    }

    static void skip(InputStream in, int count) throws IOException {
        byte[] scratch = null;
        while (count > 0) {
            int n = (int) in.skip(count);
            if (n <= 0) {
                if (scratch == null) {
                    scratch = new byte[512];
                }
                n = in.read(scratch, 0, Math.min(count, scratch.length));
                if (n < 0) {
                    return;
                }
            }
            count -= n;
        }
    }
}
