package arena.media;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Reads a picture sent by a server, within limits the phone can cope with.
 *
 * Are.na serves small versions of its pictures, but a GIF only as the file that
 * was uploaded, which may be megabytes of animation. Only the first frame of a
 * GIF is read, and the result is a GIF of its own.
 */
public final class WebPicture {
    /** The most that is kept of one picture. */
    public static final int LIMIT = 512 * 1024;
    /* Decoded, this many pixels take 6 MB. */
    private static final int MAX_PIXELS = 1500 * 1000;
    private static final int EXTENSION = 0x21;
    private static final int IMAGE = 0x2c;
    private static final int TRAILER = 0x3b;

    private final InputStream in;
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final byte[] buffer = new byte[1024];

    private WebPicture(InputStream in) {
        this.in = in;
    }

    /**
     * @return the picture's file, or null if it is too large to show or is not
     *         whole. The rest of the input may be left unread.
     * @throws IOException if reading fails
     */
    public static byte[] read(InputStream in) throws IOException {
        WebPicture picture = new WebPicture(in);
        // "GIF8" starts a GIF.
        if (!picture.copy(4)) {
            return null;
        }
        byte[] start = picture.out.toByteArray();
        boolean gif = start[0] == 'G' && start[1] == 'I' && start[2] == 'F' && start[3] == '8';
        return gif ? picture.firstFrame() : picture.whole();
    }

    private byte[] whole() throws IOException {
        while (true) {
            int n = in.read(buffer, 0, buffer.length);
            if (n < 0) {
                return out.toByteArray();
            }
            if (out.size() + n > LIMIT) {
                return null;
            }
            out.write(buffer, 0, n);
        }
    }

    private byte[] firstFrame() throws IOException {
        // The rest of the signature, then the size of the screen and its colours.
        if (!copy(2)) {
            return null;
        }
        int width = number();
        int height = number();
        int packed = next();
        if (width < 0 || height < 0 || packed < 0
                || (long) width * height > MAX_PIXELS || !copy(2) || !colours(packed)) {
            return null;
        }
        while (true) {
            int kind = next();
            if (kind == EXTENSION) {
                // Its label, then its blocks.
                if (!copy(1) || !blocks()) {
                    return null;
                }
            } else if (kind == IMAGE) {
                // Where the frame goes and how large it is.
                if (!copy(8)) {
                    return null;
                }
                int flags = next();
                // Its own colours, the smallest code size, then the picture.
                if (flags < 0 || !colours(flags) || !copy(1) || !blocks()) {
                    return null;
                }
                out.write(TRAILER);
                return out.toByteArray();
            } else {
                // The end, or something else, before there was any picture.
                return null;
            }
        }
    }

    /* The colour table, if these flags say there is one. */
    private boolean colours(int flags) throws IOException {
        return (flags & 0x80) == 0 || copy(3 << ((flags & 7) + 1));
    }

    /* A chain of blocks, each led by its length, up to the empty one. */
    private boolean blocks() throws IOException {
        int length;
        do {
            length = next();
            if (length < 0 || !copy(length)) {
                return false;
            }
        } while (length > 0);
        return true;
    }

    /* Two bytes, the lower one first; -1 at the end of the input. */
    private int number() throws IOException {
        int low = next();
        int high = next();
        return high < 0 ? -1 : high << 8 | low;
    }

    /* One byte, copied; -1 at the end of the input or past the limit. */
    private int next() throws IOException {
        int b = out.size() < LIMIT ? in.read() : -1;
        if (b >= 0) {
            out.write(b);
        }
        return b;
    }

    /* False if the input ends first or the limit is reached. */
    private boolean copy(int length) throws IOException {
        if (out.size() + length > LIMIT) {
            return false;
        }
        while (length > 0) {
            int n = in.read(buffer, 0, Math.min(length, buffer.length));
            if (n < 0) {
                return false;
            }
            out.write(buffer, 0, n);
            length -= n;
        }
        return true;
    }
}
