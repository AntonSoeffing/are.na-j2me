package arena.net;

import java.io.IOException;
import java.io.InputStream;

/** Buffered reading of one connection: header lines, then body bytes. */
final class HttpInput {
    private final InputStream in;
    private final byte[] buffer = new byte[2048];
    private int position;
    private int limit;

    HttpInput(InputStream in) {
        this.in = in;
    }

    /** Like InputStream.read, and never waits while buffered bytes remain. */
    int read(byte[] out, int off, int len) throws IOException {
        if (position == limit) {
            if (len >= buffer.length) {
                return in.read(out, off, len);
            }
            if (!fill()) {
                return -1;
            }
        }
        int n = Math.min(len, limit - position);
        System.arraycopy(buffer, position, out, off, n);
        position += n;
        return n;
    }

    /**
     * Reads up to the next line feed and drops the line ending. A line longer
     * than max is cut off there; the rest of it is skipped.
     */
    String readLine(int max) throws IOException {
        StringBuffer line = new StringBuffer();
        while (true) {
            if (position == limit && !fill()) {
                throw new IOException("Connection closed");
            }
            int c = buffer[position++] & 255;
            if (c == '\n') {
                return line.toString();
            }
            if (c != '\r' && line.length() < max) {
                line.append((char) c);
            }
        }
    }

    private boolean fill() throws IOException {
        int n = 0;
        while (n == 0) {
            n = in.read(buffer, 0, buffer.length);
        }
        if (n < 0) {
            return false;
        }
        position = 0;
        limit = n;
        return true;
    }
}
