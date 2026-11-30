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

    public void open(String host, int port) throws IOException {
        socket = (SocketConnection) Connector.open(
                "socket://" + host + ":" + port, Connector.READ_WRITE);
    }

    public InputStream openInputStream() throws IOException {
        return socket.openInputStream();
    }

    public OutputStream openOutputStream() throws IOException {
        return socket.openOutputStream();
    }

    public void close() {
        try {
            if (socket != null) {
                socket.close();
            }
        } catch (IOException ignored) {
        }
        socket = null;
    }
}
