package arena.net;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** One open connection to a server. */
public interface Link {
    InputStream input() throws IOException;

    OutputStream output() throws IOException;

    /** Says whether a reply is due, so that silence now means the link is stuck. */
    void expectTraffic(boolean expected);

    /** Never throws. May be called from another thread to unblock a read. */
    void close();
}
