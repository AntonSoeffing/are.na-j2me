package arena.net;

import arena.tls.Transport;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Timer;
import java.util.TimerTask;

/**
 * Closes a connection on which nothing has moved for too long, so that a
 * blocked read or write fails. MIDP sockets have no timeout of their own, and
 * EDGE connections sometimes stall. It starts watching once the socket is open:
 * opening it can wait on a permission prompt.
 */
public final class StallGuard implements Transport {
    private static final String STALLED = "Connection stalled";

    private final Transport inner;
    private final int limit;
    private Timer timer;
    private volatile long lastTraffic;
    private volatile boolean watching;
    private volatile boolean stalled;

    public StallGuard(Transport inner, int limit) {
        this.inner = inner;
        this.limit = limit;
    }

    public void open(String host, int port) throws IOException {
        inner.open(host, port);
        watch(true);
        TimerTask check = new TimerTask() {
            public void run() {
                if (watching && System.currentTimeMillis() - lastTraffic > limit) {
                    watching = false;
                    stalled = true;
                    inner.close();
                }
            }
        };
        long period = Math.max(limit / 8, 20);
        synchronized (this) {
            timer = new Timer();
            timer.schedule(check, period, period);
        }
    }

    public void watch(boolean on) {
        lastTraffic = System.currentTimeMillis();
        watching = on;
    }

    /** Counts the silence from this much later, until something moves. */
    public void grace(int milliseconds) {
        lastTraffic = System.currentTimeMillis() + milliseconds;
    }

    public InputStream openInputStream() throws IOException {
        final InputStream in = inner.openInputStream();
        return new InputStream() {
            public int read() throws IOException {
                int b;
                try {
                    b = in.read();
                } catch (IOException e) {
                    throw failure(e);
                }
                moved(b);
                return b;
            }

            public int read(byte[] buffer, int off, int len) throws IOException {
                int n;
                try {
                    n = in.read(buffer, off, len);
                } catch (IOException e) {
                    throw failure(e);
                }
                moved(n);
                return n;
            }

            public void close() throws IOException {
                in.close();
            }
        };
    }

    public OutputStream openOutputStream() throws IOException {
        final OutputStream out = inner.openOutputStream();
        return new OutputStream() {
            public void write(int b) throws IOException {
                write(new byte[] {(byte) b}, 0, 1);
            }

            public void write(byte[] buffer, int off, int len) throws IOException {
                try {
                    out.write(buffer, off, len);
                } catch (IOException e) {
                    throw failure(e);
                }
                moved(len);
            }

            public void flush() throws IOException {
                try {
                    out.flush();
                } catch (IOException e) {
                    throw failure(e);
                }
                moved(0);
            }

            public void close() throws IOException {
                out.close();
            }
        };
    }

    public void close() {
        watching = false;
        synchronized (this) {
            if (timer != null) {
                timer.cancel();
                timer = null;
            }
        }
        inner.close();
    }

    /* A closed socket may show up as an end of stream or as any error. */
    private void moved(int n) throws IOException {
        if (stalled) {
            throw new IOException(STALLED);
        }
        if (n >= 0) {
            lastTraffic = System.currentTimeMillis();
        }
    }

    private IOException failure(IOException e) {
        return stalled ? new IOException(STALLED) : e;
    }
}
