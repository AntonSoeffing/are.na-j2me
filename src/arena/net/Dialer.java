package arena.net;

import java.io.IOException;

/** Opens connections for HttpClient. */
public interface Dialer {
    Link dial(String host, int port) throws IOException;
}
