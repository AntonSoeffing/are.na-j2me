package arena.desktop;

import arena.tls.Transport;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

/** Transport over java.net.Socket, so the phone's TLS code can run on the PC. */
final class JavaSocketTransport implements Transport {
    private Socket socket;

    public void open(String host, int port) throws IOException {
        socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), 15000);
        socket.setSoTimeout(20000);
    }

    public InputStream openInputStream() throws IOException {
        return socket.getInputStream();
    }

    public OutputStream openOutputStream() throws IOException {
        return socket.getOutputStream();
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
