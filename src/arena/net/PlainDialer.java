package arena.net;

import arena.tls.Transport;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Connections without encryption, each watched for stalls. Only for the update
 * check, which sends nothing of the user's: the phone installs over plain HTTP
 * too, and trusts a new version by its signature, not by where it came from.
 */
public final class PlainDialer implements Dialer {
    private static final int PORT = 80;

    private final TransportFactory transports;
    private final int stallTimeout;

    /** @param stallTimeout milliseconds of silence after which a connection is given up */
    public PlainDialer(TransportFactory transports, int stallTimeout) {
        this.transports = transports;
        this.stallTimeout = stallTimeout;
    }

    /** @param port ignored: HttpClient asks for that of HTTPS. */
    public Link dial(String host, int port) throws IOException {
        final StallGuard guard = new StallGuard(transports.newTransport(), stallTimeout);
        boolean opened = false;
        try {
            guard.open(host, PORT);
            final InputStream in = guard.openInputStream();
            final OutputStream out = guard.openOutputStream();
            opened = true;
            return new Link() {
                public InputStream input() {
                    return in;
                }

                public OutputStream output() {
                    return out;
                }

                public void expectTraffic(boolean expected) {
                    guard.watch(expected);
                }

                public void allowDelay(int milliseconds) {
                    guard.grace(milliseconds);
                }

                public void close() {
                    guard.close();
                }
            };
        } finally {
            if (!opened) {
                guard.close();
            }
        }
    }
}
