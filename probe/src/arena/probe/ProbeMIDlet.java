package arena.probe;

import arena.net.MidpSocketTransport;
import arena.store.Entropy;
import arena.store.SeedStore;
import arena.tls.PinnedVerifier;
import arena.tls.ServerCheckException;
import arena.tls.ServerVerifier;
import arena.tls.TinyTLS;
import arena.tls.Transport;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.CommandListener;
import javax.microedition.lcdui.Display;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.Form;
import javax.microedition.midlet.MIDlet;

/**
 * Device probe: TLS with the server check, its timings, and the saved random
 * seed; on request, what the microphone records. Sends no credentials. All times
 * are in milliseconds.
 */
public class ProbeMIDlet extends MIDlet implements CommandListener, Runnable {
    private final Command exit = new Command("Exit", Command.EXIT, 1);
    private final Command run = new Command("Run again", Command.SCREEN, 1);
    private final Command keys = new Command("Key codes", Command.SCREEN, 2);
    private final Command record = new Command("Record test", Command.SCREEN, 1);

    private Form form;
    private Entropy entropy;
    private volatile boolean running;

    protected void startApp() {
        if (form != null) {
            return;
        }
        form = new Form("Arena Probe 0.5.1");
        form.addCommand(exit);
        form.addCommand(run);
        form.addCommand(keys);
        form.addCommand(record);
        form.setCommandListener(this);
        Display.getDisplay(this).setCurrent(form);
        start();
    }

    protected void pauseApp() {
    }

    protected void destroyApp(boolean unconditional) {
        saveSeed();
    }

    public void commandAction(Command c, Displayable d) {
        if (c == exit) {
            saveSeed();
            notifyDestroyed();
        } else if (c == run) {
            start();
        } else if (c == record) {
            if (running) {
                line("wait for done");
            } else {
                running = true;
                new Thread(new RecordTest(form, new Runnable() {
                    public void run() {
                        running = false;
                    }
                })).start();
            }
        } else if (c == keys) {
            if (entropy != null) {
                Display display = Display.getDisplay(this);
                display.setCurrent(new KeyCanvas(display, form, entropy));
            }
        }
    }

    private void start() {
        if (!running) {
            running = true;
            new Thread(this).start();
        }
    }

    public void run() {
        try {
            form.deleteAll();
            long t = System.currentTimeMillis();
            if (entropy == null) {
                Entropy pool = new Entropy();
                SeedStore.load(pool);
                entropy = pool;
            }
            line("entropy " + since(t));
            line("random keys " + entropy.keyCount() + "/" + Entropy.KEYS_NEEDED
                    + (entropy.isReady() ? " ready" : " not ready"));

            // First, as it is the open question and needs one connection.
            release("api.are.na");

            // The first connection also pays for the permission prompt and
            // for bringing up mobile data, so it is not part of the figures.
            warmUp("api.are.na");

            handshake("api.are.na", "/v3/ping", 2);
            handshake("s3.amazonaws.com", "/", 1);
            handshake("images.are.na", "/", 1);
            refusal("api.are.na");
            line("done");
        } catch (Throwable e) {
            line("STOPPED " + e);
        } finally {
            running = false;
        }
    }

    private void warmUp(String host) {
        long t = System.currentTimeMillis();
        Transport transport = new MidpSocketTransport();
        try {
            transport.open(host, 443);
            line("warm-up " + since(t));
        } catch (Exception e) {
            line("warm-up FAILED " + e);
        } finally {
            transport.close();
        }
    }

    private void handshake(String host, String path, int requests) {
        line("- " + host);
        TimedTransport transport = new TimedTransport();
        TimedVerifier verifier = new TimedVerifier();
        TinyTLS tls = new TinyTLS(transport, entropy, verifier, null);
        try {
            long t0 = System.currentTimeMillis();
            tls.connect(host, 443);
            long done = System.currentTimeMillis();
            // Before open: first X25519 operation. After it: the exchange
            // with the server, including the second X25519 operation.
            line("key " + (transport.openStarted - t0)
                    + " tcp " + (transport.opened - transport.openStarted)
                    + " tls " + (done - transport.opened));
            line("of which check " + verifier.took);
            InputStream in = tls.openInputStream();
            OutputStream out = tls.openOutputStream();
            for (int i = 0; i < requests; i++) {
                long t = System.currentTimeMillis();
                out.write(("GET " + path + " HTTP/1.1\r\nHost: " + host
                        + "\r\nUser-Agent: ArenaJ2ME/0.3\r\n\r\n").getBytes());
                out.flush();
                String status = response(in);
                line("GET " + since(t) + " (" + status + ")");
            }
        } catch (Exception e) {
            line("FAILED " + e.getClass().getName() + ": " + e.getMessage());
        } finally {
            tls.close();
        }
    }

    /** Reads one whole response and returns its status code. */
    private static String response(InputStream in) throws IOException {
        String status = readLine(in);
        int length = 0;
        String header = readLine(in);
        while (header.length() > 0) {
            if (header.toLowerCase().startsWith("content-length:")) {
                length = Integer.parseInt(header.substring(15).trim());
            }
            header = readLine(in);
        }
        byte[] buffer = new byte[256];
        while (length > 0) {
            int n = in.read(buffer, 0, Math.min(length, buffer.length));
            if (n < 0) {
                throw new IOException("body cut short");
            }
            length -= n;
        }
        int space = status.indexOf(' ');
        return status.substring(space + 1, Math.min(space + 4, status.length()));
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuffer s = new StringBuffer();
        int c = in.read();
        while (c != '\n') {
            if (c < 0) {
                throw new IOException("connection closed");
            }
            if (c != '\r') {
                s.append((char) c);
            }
            c = in.read();
        }
        return s.toString();
    }

    /** With no trusted issuers the same server must be refused. */
    private void refusal(String host) {
        TinyTLS tls = new TinyTLS(new MidpSocketTransport(), entropy,
                new PinnedVerifier(new String[0][]), null);
        try {
            tls.connect(host, 443);
            line("refusal test FAILED: accepted");
        } catch (ServerCheckException expected) {
            line("refusal test ok");
        } catch (Exception e) {
            line("refusal test unclear: " + e.getMessage());
        } finally {
            tls.close();
        }
    }

    /*
     * Whether closing a socket from another thread ends a read that is waiting
     * on it, which is how a stalled connection is given up.
     */
    private void release(String host) {
        final MidpSocketTransport transport = new MidpSocketTransport();
        try {
            transport.open(host, 443);
            final InputStream in = transport.openInputStream();
            final String[] ended = new String[1];
            Thread reader = new Thread() {
                public void run() {
                    String how;
                    try {
                        // The server says nothing until it is spoken to.
                        how = "returned " + in.read();
                    } catch (Throwable e) {
                        how = "threw " + e;
                    }
                    synchronized (ended) {
                        ended[0] = how;
                        ended.notifyAll();
                    }
                }
            };
            reader.start();
            Thread.sleep(3000);
            synchronized (ended) {
                if (ended[0] != null) {
                    line("close test unclear: read " + ended[0] + " by itself");
                    return;
                }
            }
            long t = System.currentTimeMillis();
            // On a thread of its own, in case closing is what waits.
            new Thread() {
                public void run() {
                    transport.close();
                }
            }.start();
            synchronized (ended) {
                if (ended[0] == null) {
                    ended.wait(8000);
                }
                if (ended[0] == null) {
                    line("close test: read NOT released after 8 s");
                } else {
                    line("close test: released after " + since(t) + ", " + ended[0]);
                }
            }
        } catch (Exception e) {
            line("close test FAILED " + e);
        } finally {
            transport.close();
        }
    }

    private void saveSeed() {
        if (entropy != null) {
            try {
                SeedStore.save(entropy);
            } catch (Exception e) {
                line("seed not saved: " + e);
            }
        }
    }

    private static String since(long t) {
        return String.valueOf(System.currentTimeMillis() - t);
    }

    private void line(String s) {
        System.out.println(s);
        form.append(s + "\n");
    }

    /** The real server check, timed. */
    private static final class TimedVerifier implements ServerVerifier {
        private final PinnedVerifier pinned = new PinnedVerifier();
        long took;

        public void verify(String host, byte[] certificate, byte[] signed, byte[] signature)
                throws IOException {
            long t = System.currentTimeMillis();
            pinned.verify(host, certificate, signed, signature);
            took = System.currentTimeMillis() - t;
        }
    }

    /** Notes when the socket was asked for and when it was ready. */
    private static final class TimedTransport implements Transport {
        private final MidpSocketTransport socket = new MidpSocketTransport();
        long openStarted;
        long opened;

        public void open(String host, int port) throws IOException {
            openStarted = System.currentTimeMillis();
            socket.open(host, port);
            opened = System.currentTimeMillis();
        }

        public InputStream openInputStream() throws IOException {
            return socket.openInputStream();
        }

        public OutputStream openOutputStream() throws IOException {
            return socket.openOutputStream();
        }

        public void close() {
            socket.close();
        }
    }
}
