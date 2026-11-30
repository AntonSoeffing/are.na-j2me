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

    /** Allows this much silence, on top of the usual, before the next traffic. */
    void allowDelay(int milliseconds);

    /** Never throws. May be called from another thread to unblock a read. */
    void close();
}
