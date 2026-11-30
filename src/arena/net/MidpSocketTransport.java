package arena.net;

import arena.tls.Transport;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import javax.microedition.io.Connector;
import javax.microedition.io.SocketConnection;

/** Transport over a MIDP socket. Port 443 needs a signed MIDlet suite. */
public final class MidpSocketTransport implements Transport {
    private SocketConnection socket;
    private InputStream in;
    private OutputStream out;

    public void open(String host, int port) throws IOException {
        socket = (SocketConnection) Connector.open(
                "socket://" + host + ":" + port, Connector.READ_WRITE);
    }

    public InputStream openInputStream() throws IOException {
        in = socket.openInputStream();
        return in;
    }

    public OutputStream openOutputStream() throws IOException {
        out = socket.openOutputStream();
        return out;
    }

    /*
     * The streams are closed too: in MIDP a connection stays open as long as
     * any of its streams is, and a blocked read would not be released.
     */
    public void close() {
        InputStream i = in;
        OutputStream o = out;
        SocketConnection s = socket;
        in = null;
        out = null;
        socket = null;
        try {
            if (i != null) {
                i.close();
            }
        } catch (IOException ignored) {
        }
        try {
            if (o != null) {
                o.close();
            }
        } catch (IOException ignored) {
        }
        try {
            if (s != null) {
                s.close();
            }
        } catch (IOException ignored) {
        }
    }
}
