package arena.emutest;

import arena.net.Dialer;
import arena.net.Link;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Vector;

/** Answers the app's requests with made-up data, without a network. */
final class FakeAreNa implements Dialer {
    static final int NORMAL = 0;
    /* Never answers, until the connection is closed. */
    static final int SILENT = 1;
    static final int REJECTING = 2;

    private static final String UPLOAD = "/arena_images-temp/uploads/u/p.jpg?signature=1";

    volatile int mode = NORMAL;
    /* The next block is created, but its reply is lost. */
    volatile boolean loseBlockReply;
    int dials;
    int requests;
    String lastRequest = "";
    /* The bodies of the block requests that arrived. */
    final Vector blocks = new Vector();
    /* The bodies of the channel requests that arrived. */
    final Vector channels = new Vector();
    /* The length of the last file uploaded, and its request. */
    volatile int uploaded = -1;
    volatile String lastPut = "";

    public synchronized Link dial(String host, int port) {
        dials++;
        return new Connection();
    }

    private final class Connection implements Link {
        private final ByteArrayOutputStream sent = new ByteArrayOutputStream();
        private InputStream reply;
        private boolean closed;

        public InputStream input() {
            return new InputStream() {
                public int read() throws IOException {
                    byte[] one = new byte[1];
                    return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
                }

                public int read(byte[] b, int off, int len) throws IOException {
                    InputStream from = await();
                    return from.read(b, off, len);
                }
            };
        }

        public OutputStream output() {
            return new OutputStream() {
                public void write(int b) {
                    sent.write(b);
                }

                public void write(byte[] b, int off, int len) {
                    sent.write(b, off, len);
                }

                public void flush() throws IOException {
                    lastRequest = new String(sent.toByteArray());
                    sent.reset();
                    requests++;
                    answer(lastRequest);
                }
            };
        }

        public void expectTraffic(boolean expected) {
        }

        public void allowDelay(int milliseconds) {
        }

        public synchronized void close() {
            closed = true;
            notifyAll();
        }

        private synchronized InputStream await() throws IOException {
            while (!closed && reply == null) {
                try {
                    wait();
                } catch (InterruptedException e) {
                    throw new IOException("interrupted");
                }
            }
            if (closed) {
                throw new IOException("closed");
            }
            return reply;
        }

        private synchronized void answer(String request) throws IOException {
            if (mode == SILENT) {
                reply = null;
                return;
            }
            String body = request.substring(request.indexOf("\r\n\r\n") + 4);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (mode == REJECTING) {
                text(out, "HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\n\r\n");
            } else if (request.startsWith("GET /v3/me ")) {
                body(out, "{\"id\":42,\"type\":\"User\",\"name\":\"Test Person\"}");
            } else if (request.startsWith("GET /v3/ping ")) {
                body(out, "{}");
            } else if (request.startsWith("POST /v3/uploads/presign ")) {
                body(out, "{\"files\":[{\"upload_url\":\"https://s3.amazonaws.com" + UPLOAD
                        + "\",\"key\":\"uploads/u/p.jpg\"}],\"expires_in\":3600}");
            } else if (request.startsWith("PUT " + UPLOAD + " ")) {
                uploaded = body.length();
                lastPut = request;
                body(out, "");
            } else if (request.startsWith("POST /v3/channels ")) {
                channels.addElement(body);
                body(out, "{\"id\":999,\"type\":\"Channel\",\"title\":\"Made on the phone\","
                        + "\"visibility\":\"private\"}");
            } else if (request.startsWith("POST /v3/blocks ")) {
                blocks.addElement(body);
                if (loseBlockReply) {
                    loseBlockReply = false;
                } else {
                    body(out, "{}");
                }
            } else if (request.startsWith("GET /v3/channels/")) {
                body(out, contents());
            } else if (request.indexOf("&page=1 ") > 0) {
                body(out, firstPage());
            } else {
                byte[] packed = unhex(Fixtures.PAGE_TWO_GZIP_HEX);
                text(out, "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n"
                        + "Content-Encoding: gzip\r\n\r\n");
                for (int p = 0; p < packed.length; p += 100) {
                    int n = Math.min(100, packed.length - p);
                    text(out, Integer.toHexString(n) + "\r\n");
                    out.write(packed, p, n);
                    text(out, "\r\n");
                }
                text(out, "0\r\n\r\n");
            }
            reply = new ByteArrayInputStream(out.toByteArray());
            notifyAll();
        }
    }

    /* The blocks created so far, as a channel would list them: just their marks. */
    private String contents() {
        StringBuffer data = new StringBuffer();
        for (int i = 0; i < blocks.size(); i++) {
            String block = (String) blocks.elementAt(i);
            int from = block.indexOf("\"metadata\":");
            int to = block.indexOf('}', from);
            data.append(i > 0 ? "," : "").append('{').append(block.substring(from, to + 1))
                    .append('}');
        }
        return "{\"data\":[" + data + "]}";
    }

    private static String firstPage() {
        String[] visibility = {"private", "public", "closed"};
        StringBuffer data = new StringBuffer();
        for (int i = 0; i < 20; i++) {
            if (i > 0) {
                data.append(',');
            }
            data.append("{\"id\":").append(100 + i)
                    .append(",\"type\":\"Channel\",\"slug\":\"c\",\"title\":\"Channel number ")
                    .append(i + 1).append("\",\"visibility\":\"").append(visibility[i % 3])
                    .append("\",\"updated_at\":\"2026-07-08T13:43:41Z\",\"counts\":{\"contents\":")
                    .append(i * 13).append("}}");
        }
        return "{\"meta\":{\"total_count\":40,\"has_more_pages\":true},\"data\":[" + data + "]}";
    }

    private static void body(ByteArrayOutputStream out, String json) throws IOException {
        text(out, "HTTP/1.1 200 OK\r\nContent-Length: " + json.length() + "\r\n\r\n" + json);
    }

    private static void text(ByteArrayOutputStream out, String s) throws IOException {
        out.write(s.getBytes());
    }

    static byte[] unhex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return b;
    }
}
