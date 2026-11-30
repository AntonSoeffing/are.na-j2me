package arena.net;

import java.io.IOException;
import java.io.InputStream;

/**
 * One response body as it arrives: a known length, chunks, or everything until
 * the connection closes. A body that ends early is an error.
 */
final class BodyStream extends InputStream {
    static final int UNTIL_CLOSE = -1;
    static final int CHUNKED = -2;

    private static final int MAX_LINE = 256;
    private static final int MAX_TRAILERS = 32;

    private final HttpInput in;
    private final boolean chunked;
    private final boolean untilClose;
    /* Bytes left in the body, or in the current chunk. */
    private int left;
    private boolean inChunks;
    private boolean done;

    BodyStream(HttpInput in, int length) {
        this.in = in;
        chunked = length == CHUNKED;
        untilClose = length == UNTIL_CLOSE;
        left = length > 0 ? length : 0;
        done = length == 0;
    }

    public int read() throws IOException {
        byte[] one = new byte[1];
        return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
    }

    public int read(byte[] out, int off, int len) throws IOException {
        if (len == 0) {
            return 0;
        }
        if (chunked && !done && left == 0) {
            nextChunk();
        }
        if (done) {
            return -1;
        }
        int n = in.read(out, off, untilClose ? len : Math.min(len, left));
        if (n < 0) {
            if (untilClose) {
                done = true;
                return -1;
            }
            throw new IOException("Response cut short");
        }
        if (!untilClose) {
            left -= n;
            if (left == 0 && !chunked) {
                done = true;
            }
        }
        return n;
    }

    private void nextChunk() throws IOException {
        if (inChunks && in.readLine(MAX_LINE).length() != 0) {
            throw new IOException("Bad chunk");
        }
        inChunks = true;
        String line = in.readLine(MAX_LINE);
        int end = line.indexOf(';');
        String size = (end < 0 ? line : line.substring(0, end)).trim();
        if (size.length() < 1 || size.length() > 7) {
            throw new IOException("Bad chunk size");
        }
        int value = 0;
        for (int i = 0; i < size.length(); i++) {
            int digit = Character.digit(size.charAt(i), 16);
            if (digit < 0) {
                throw new IOException("Bad chunk size");
            }
            value = value * 16 + digit;
        }
        if (value > 0) {
            left = value;
            return;
        }
        for (int i = 0; in.readLine(MAX_LINE).length() != 0; i++) {
            if (i >= MAX_TRAILERS) {
                throw new IOException("Too many trailers");
            }
        }
        done = true;
    }
}
