package arena.net;

import java.io.IOException;
import java.io.InputStream;

/** The body of a request, which can be read once for every try. */
public interface RequestBody {
    int length();

    /** A new stream of exactly length() bytes. */
    InputStream open() throws IOException;
}
