package arena.net;

import arena.tls.RandomSource;
import arena.tls.ServerVerifier;
import arena.tls.TinyTLS;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Connections over our own TLS, each watched for stalls. */
public final class TlsDialer implements Dialer {
    private final TransportFactory transports;
    private final RandomSource random;
    private final ServerVerifier verifier;
    private final int stallTimeout;
    /* The key pair for the next connection, or null. */
    private byte[][] spare;

    /** @param stallTimeout milliseconds of silence after which a connection is given up */
    public TlsDialer(TransportFactory transports, RandomSource random,
            ServerVerifier verifier, int stallTimeout) {
        this.transports = transports;
        this.random = random;
        this.verifier = verifier;
        this.stallTimeout = stallTimeout;
    }

    /** Does ahead of time the part of the next connection that needs no network. */
    public void prepare() {
        synchronized (this) {
            if (spare != null) {
                return;
            }
        }
        byte[][] pair = TinyTLS.newKeyPair(random);
        synchronized (this) {
            spare = pair;
        }
    }

    public Link dial(String host, int port) throws IOException {
        final StallGuard guard = new StallGuard(transports.newTransport(), stallTimeout);
        final TinyTLS tls = new TinyTLS(guard, random, verifier, null);
        synchronized (this) {
            // A pair is used once, whether or not the connection succeeds.
            tls.useKeyPair(spare);
            spare = null;
        }
        boolean connected = false;
        try {
            tls.connect(host, port);
            connected = true;
        } finally {
            if (!connected) {
                tls.close();
                guard.close();
            }
        }
        return new Link() {
            public InputStream input() {
                return tls.openInputStream();
            }

            public OutputStream output() {
                return tls.openOutputStream();
            }

            public void expectTraffic(boolean expected) {
                guard.watch(expected);
            }

            public void allowDelay(int milliseconds) {
                guard.grace(milliseconds);
            }

            public void close() {
                // Not tls.close(): closing the socket is all that is needed, and
                // it is safe while another thread is reading.
                guard.close();
            }
        };
    }
}
