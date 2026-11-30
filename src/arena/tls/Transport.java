package arena.tls;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * The byte pipe under TLS: a MIDP socket on the phone, a java.net.Socket
 * on the desktop. One instance carries one connection.
 */
public interface Transport {
    void open(String host, int port) throws IOException;

    InputStream openInputStream() throws IOException;

    OutputStream openOutputStream() throws IOException;

    /** Never throws; safe to call after a failed open. */
    void close();
}
