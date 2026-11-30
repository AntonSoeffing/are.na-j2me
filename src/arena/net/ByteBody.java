package arena.net;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

/** A request body held in memory. */
public final class ByteBody implements RequestBody {
    private final byte[] bytes;

    public ByteBody(byte[] bytes) {
        this.bytes = bytes;
    }

    public int length() {
        return bytes.length;
    }

    public InputStream open() {
        return new ByteArrayInputStream(bytes);
    }
}
