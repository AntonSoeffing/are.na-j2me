package arena.desktop;

import arena.net.Dialer;
import arena.net.Link;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Random;

/**
 * Stands in for the network under HttpClient. Each connection takes the next
 * script: the replies it gives, one per request, after which it is at its end.
 * Replies arrive in pieces of random size.
 */
final class ScriptedServer implements Dialer {
    private final LinkedList<byte[][]> scripts = new LinkedList<byte[][]>();
    private final Random random = new Random(7);
    final List<String> requests = new ArrayList<String>();
    int dials;
    int closed;
    /* The last extra silence a link was told to allow. */
    int allowed;
    /* The host of each connection. */
    final List<String> hosts = new ArrayList<String>();
    IOException refusal;
    /* So many connections more run out of memory. */
    int shortages;

    /** The next connection answers with these, in order. */
    ScriptedServer connection(byte[]... replies) {
        scripts.add(replies);
        return this;
    }

    public Link dial(String host, int port) throws IOException {
        dials++;
        hosts.add(host);
        if (shortages > 0) {
            shortages--;
            throw new OutOfMemoryError("scripted");
        }
        if (refusal != null) {
            throw refusal;
        }
        if (scripts.isEmpty()) {
            throw new IOException("nothing listening");
        }
        final byte[][] replies = scripts.removeFirst();
        return new Link() {
            private final ByteArrayOutputStream sent = new ByteArrayOutputStream();
            private int answered;
            private InputStream reply = new ByteArrayInputStream(new byte[0]);
            private boolean shut;

            public InputStream input() {
                return new InputStream() {
                    public int read() throws IOException {
                        byte[] one = new byte[1];
                        return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
                    }

                    public int read(byte[] b, int off, int len) throws IOException {
                        if (shut) {
                            throw new IOException("closed");
                        }
                        int piece = 1 + random.nextInt(random.nextBoolean() ? 7 : 900);
                        return reply.read(b, off, Math.min(len, piece));
                    }
                };
            }

            public OutputStream output() {
                return new OutputStream() {
                    public void write(int b) {
                        sent.write(b);
                    }

                    public void flush() throws IOException {
                        if (shut) {
                            throw new IOException("closed");
                        }
                        // One character per byte, so that bodies can be compared.
                        requests.add(new String(sent.toByteArray(), "ISO-8859-1"));
                        sent.reset();
                        // Past the script the server has hung up: no more bytes.
                        reply = new ByteArrayInputStream(
                                answered < replies.length ? replies[answered++] : new byte[0]);
                    }
                };
            }

            public void expectTraffic(boolean expected) {
            }

            public void allowDelay(int milliseconds) {
                allowed = milliseconds;
            }

            public void close() {
                if (!shut) {
                    shut = true;
                    closed++;
                }
            }
        };
    }
}
