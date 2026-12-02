package arena.desktop;

import static arena.desktop.Checks.check;
import static arena.desktop.Checks.equal;

import arena.net.GzipInputStream;
import arena.net.HttpClient;
import arena.net.HttpResponse;
import arena.net.HttpStatusException;
import arena.net.NoConnectionException;
import arena.net.ResponseHandler;
import arena.net.StallGuard;
import arena.tls.ServerCheckException;
import arena.tls.Transport;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.Random;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.GZIPOutputStream;

/** Offline checks of the inflater, the HTTP client and the stall guard. */
public final class NetTest {
    public static void main(String[] args) throws Exception {
        inflate();
        damaged();
        responses();
        retries();
        stalls();
        System.out.println("network: " + Checks.count + " checks passed");
    }

    // ---- gzip against the JDK ----

    private static void inflate() throws Exception {
        Random random = new Random(11);
        byte[][] samples = {
            new byte[0],
            {42},
            "hello hello hello hello".getBytes("US-ASCII"),
            noise(random, 1),
            noise(random, 70000),
            new byte[200000],
            text(random, 300),
            text(random, 130000),
            repeats(random, 150000),
            skewed(random, 100000),
        };
        int[] levels = {0, 1, 6, 9};
        int[] strategies = {Deflater.DEFAULT_STRATEGY, Deflater.FILTERED, Deflater.HUFFMAN_ONLY};
        for (byte[] sample : samples) {
            for (int level : levels) {
                for (int strategy : strategies) {
                    byte[] packed = gzip(sample, level, strategy);
                    equal(sample, inflate(packed, random), "inflate " + sample.length
                            + " bytes, level " + level + ", strategy " + strategy);
                }
            }
        }
        for (int i = 0; i < 300; i++) {
            byte[] sample = i % 2 == 0 ? text(random, random.nextInt(5000))
                    : repeats(random, random.nextInt(5000));
            equal(sample, inflate(gzip(sample, 1 + random.nextInt(9), 0), random), "random " + i);
        }

        // All the optional header fields.
        byte[] sample = text(random, 1000);
        byte[] plain = gzip(sample, 6, 0);
        ByteArrayOutputStream withFields = new ByteArrayOutputStream();
        withFields.write(plain, 0, 10);
        withFields.write(new byte[] {3, 0, 1, 2, 3});
        withFields.write("name\0comment\0".getBytes("US-ASCII"));
        withFields.write(new byte[] {9, 9});
        withFields.write(plain, 10, plain.length - 10);
        byte[] extended = withFields.toByteArray();
        extended[3] = 4 | 8 | 16 | 2;
        equal(sample, inflate(extended, random), "optional header fields");
    }

    /* Damaged input must end in an IOException or, if harmless, the right data. */
    private static void damaged() throws Exception {
        Random random = new Random(12);
        byte[][] samples = {text(random, 4000), repeats(random, 4000), noise(random, 600)};
        for (int i = 0; i < 20000; i++) {
            byte[] sample = samples[i % samples.length];
            byte[] packed = gzip(sample, i % 5 == 0 ? 0 : 6, 0);
            byte[] bad;
            if (i % 4 == 0) {
                bad = Arrays.copyOf(packed, random.nextInt(packed.length));
            } else {
                bad = packed.clone();
                for (int n = random.nextInt(3); n >= 0; n--) {
                    // The first ten bytes include fields that are ignored.
                    bad[10 + random.nextInt(bad.length - 10)] ^= 1 + random.nextInt(255);
                }
            }
            if (Arrays.equals(bad, packed)) {
                continue;
            }
            try {
                byte[] out = inflate(bad, random);
                equal(sample, out, "damaged stream " + i + " gave other data");
            } catch (IOException expected) {
                Checks.count++;
            }
        }
        for (int i = 0; i < 5000; i++) {
            byte[] junk = noise(random, 10 + random.nextInt(300));
            System.arraycopy(new byte[] {31, -117, 8, 0}, 0, junk, 0, 4);
            try {
                inflate(junk, random);
                check(false, "junk accepted " + i);
            } catch (IOException expected) {
                Checks.count++;
            }
        }
    }

    private static byte[] inflate(byte[] packed, Random random) throws IOException {
        InputStream in = new GzipInputStream(new ByteArrayInputStream(packed));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[5000];
        while (true) {
            if (random.nextInt(8) == 0) {
                int b = in.read();
                if (b < 0) {
                    break;
                }
                out.write(b);
            } else {
                int off = random.nextInt(100);
                int len = 1 + random.nextInt(random.nextBoolean() ? 5 : 4000);
                int n = in.read(buffer, off, len);
                if (n < 0) {
                    break;
                }
                check(n > 0 && n <= len, "read length " + n);
                Checks.count--; // not worth counting
                out.write(buffer, off, n);
            }
            if (out.size() > 1000000) {
                throw new IOException("runaway");
            }
        }
        check(in.read() < 0, "stays at the end");
        Checks.count--;
        return out.toByteArray();
    }

    static byte[] gzip(byte[] data, final int level, final int strategy) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        GZIPOutputStream out = new GZIPOutputStream(bytes) {
            {
                def.setLevel(level);
                def.setStrategy(strategy);
            }
        };
        out.write(data);
        out.close();
        byte[] packed = bytes.toByteArray();
        CRC32 crc = new CRC32();
        crc.update(data);
        check(packed[packed.length - 8] == (byte) crc.getValue(), "test data is gzip");
        Checks.count--;
        return packed;
    }

    private static byte[] noise(Random random, int length) {
        byte[] b = new byte[length];
        random.nextBytes(b);
        return b;
    }

    private static byte[] text(Random random, int length) {
        String[] words = {"{\"id\":", "\"title\":", "channel", "are.na", " ", "123456", "},", "é"};
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while (out.size() < length) {
            byte[] w = words[random.nextInt(words.length)].getBytes();
            out.write(w, 0, w.length);
        }
        return Arrays.copyOf(out.toByteArray(), length);
    }

    /* Long matches at all distances up to the whole window. */
    private static byte[] repeats(Random random, int length) {
        byte[] b = noise(random, length);
        int p = 300;
        while (p < length) {
            int distance = 1 + random.nextInt(Math.min(p, 32768));
            int run = 3 + random.nextInt(400);
            for (int i = 0; i < run && p < length; i++, p++) {
                b[p] = b[p - distance];
            }
            p += random.nextInt(4);
        }
        return b;
    }

    /* Very uneven symbol frequencies, which give codes longer than nine bits. */
    private static byte[] skewed(Random random, int length) {
        byte[] b = new byte[length];
        for (int i = 0; i < length; i++) {
            int v = 0;
            while (v < 40 && random.nextInt(3) != 0) {
                v++;
            }
            b[i] = (byte) (random.nextInt(500) == 0 ? random.nextInt(256) : v);
        }
        return b;
    }

    // ---- HTTP ----

    /** Keeps the body of the last call. */
    static final class Body implements ResponseHandler {
        String text;
        int calls;
        int take = Integer.MAX_VALUE;

        public void handle(HttpResponse response) throws IOException {
            calls++;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[64];
            InputStream in = response.body();
            while (bytes.size() < take) {
                int n = in.read(buffer);
                if (n < 0) {
                    break;
                }
                bytes.write(buffer, 0, n);
            }
            text = bytes.toString("UTF-8");
        }
    }

    static byte[] reply(String text) throws IOException {
        return text.getBytes("ISO-8859-1");
    }

    static byte[] ok(String body) throws IOException {
        return reply("HTTP/1.1 200 OK\r\nContent-Length: " + body.length() + "\r\n\r\n" + body);
    }

    static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.write(part, 0, part.length);
        }
        return out.toByteArray();
    }

    static byte[] chunked(byte[] body, Random random, String extraHeaders) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(reply("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n" + extraHeaders + "\r\n"));
        int p = 0;
        while (p < body.length) {
            int n = Math.min(body.length - p, 1 + random.nextInt(700));
            out.write(reply(Integer.toHexString(n) + (random.nextBoolean() ? ";x=1" : "") + "\r\n"));
            out.write(body, p, n);
            out.write(reply("\r\n"));
            p += n;
        }
        out.write(reply("0\r\nX-Trailer: yes\r\n\r\n"));
        return out.toByteArray();
    }

    private static HttpClient client(ScriptedServer server) {
        return new HttpClient("api.are.na", server, 0);
    }

    private static void responses() throws Exception {
        Random random = new Random(13);
        String long3 = new String(text(random, 5000), "ISO-8859-1");
        byte[] packed = gzip(long3.getBytes("ISO-8859-1"), 6, 0);

        // Many replies of every kind on one connection.
        ScriptedServer server = new ScriptedServer().connection(
                ok("first"),
                reply("HTTP/1.1 200 OK\r\ncontent-LENGTH:0\r\n\r\n"),
                chunked(reply("second"), random, ""),
                chunked(packed, random, "Content-Encoding: gzip\r\n"),
                join(reply("HTTP/1.1 200 OK\r\nContent-Encoding: gzip\r\nContent-Length: "
                        + packed.length + "\r\n\r\n"), packed),
                join(reply("HTTP/1.1 100 Continue\r\n\r\n"), ok("after continue")),
                reply("HTTP/1.1 204 No Content\r\n\r\n"),
                reply("HTTP/1.1 200 OK\r\nSet-Cookie: " + new String(new char[5000]).replace('\0', 'c')
                        + "\r\nContent-Length: 4\r\n\r\nlong"),
                ok("last"));
        HttpClient http = client(server);
        String[] expected = {"first", "", "second", long3, long3, "after continue", "", "long", "last"};
        for (int i = 0; i < expected.length; i++) {
            Body body = new Body();
            http.get("/x" + i, "A: b\r\n", body);
            equal(new String(expected[i].getBytes("ISO-8859-1"), "UTF-8"), body.text, "reply " + i);
        }
        check(server.dials == 1, "one connection for all");
        equal("GET /x0 HTTP/1.1\r\nHost: api.are.na\r\nA: b\r\n\r\n", server.requests.get(0), "request");
        http.close();
        check(server.closed == 1, "close closes");

        // What the handler leaves unread is skipped.
        server = new ScriptedServer().connection(chunked(reply(long3), random, ""), ok("next"));
        http = client(server);
        Body partial = new Body();
        partial.take = 10;
        http.get("/a", "", partial);
        Body next = new Body();
        http.get("/b", "", next);
        equal("next", next.text, "reply after a partly read one");
        check(server.dials == 1, "connection kept");

        // Replies after which the connection cannot be used again.
        String[] last = {
            "HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Length: 3\r\n\r\nbye",
            "HTTP/1.0 200 OK\r\nContent-Length: 3\r\n\r\nbye",
            "HTTP/1.1 200 OK\r\n\r\nbye",
        };
        for (String text : last) {
            server = new ScriptedServer().connection(reply(text)).connection(ok("new"));
            http = client(server);
            Body body = new Body();
            http.get("/a", "", body);
            equal("bye", body.text, "closing reply");
            check(server.closed == 1, "closed after " + text);
            http.get("/b", "", body);
            equal("new", body.text, "then a new connection");
        }

        // Too much left unread: cheaper to reconnect.
        String huge = new String(new char[100000]).replace('\0', 'h');
        server = new ScriptedServer().connection(ok(huge));
        http = client(server);
        partial = new Body();
        partial.take = 10;
        http.get("/a", "", partial);
        check(server.closed == 1, "huge remainder drops the connection");
    }

    private static void retries() throws Exception {
        // A connection the server dropped while idle costs no attempt.
        ScriptedServer server = new ScriptedServer().connection(ok("1"))
                .connection(reply("")).connection(reply("")).connection(ok("2"));
        HttpClient http = client(server);
        Body body = new Body();
        http.get("/a", "", body);
        http.get("/b", "", body);
        equal("2", body.text, "reply after a stale connection and two failures");
        check(server.dials == 4, "dials " + server.dials);

        // Bodies cut short, in each framing, are fetched again.
        byte[][] broken = {
            reply("HTTP/1.1 200 OK\r\nContent-Length: 10\r\n\r\nhalf"),
            reply("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n4\r\nhalf\r\n"),
            reply("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nzz\r\n"),
            reply("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nffffffff\r\n"),
            reply("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n1\r\nab\r\n0\r\n\r\n"),
            reply("HTTP/1.1 200 OK\r\nContent-Length: -4\r\n\r\n"),
            reply("HTTP/1.1 200 OK\r\nContent-Encoding: br\r\nContent-Length: 0\r\n\r\n"),
            reply("SSH-2.0-hello\r\n"),
        };
        for (byte[] bad : broken) {
            server = new ScriptedServer().connection(bad).connection(ok("whole"));
            body = new Body();
            client(server).get("/a", "", body);
            equal("whole", body.text, "retried " + new String(bad, "US-ASCII"));
            check(server.dials == 2 && server.closed == 1, "on a new connection");
        }

        // Three failures are the end.
        server = new ScriptedServer();
        try {
            client(server).get("/a", "", new Body());
            check(false, "no server");
        } catch (IOException e) {
            check(server.dials == HttpClient.ATTEMPTS, "attempts " + server.dials);
        }

        // 5xx is retried, 4xx is not; neither reaches the handler.
        byte[] unavailable = reply("HTTP/1.1 503 Unavailable\r\nContent-Length: 0\r\n\r\n");
        server = new ScriptedServer().connection(unavailable).connection(ok("up"));
        body = new Body();
        client(server).get("/a", "", body);
        check("up".equals(body.text) && body.calls == 1, "503 then success");

        server = new ScriptedServer().connection(unavailable).connection(unavailable)
                .connection(unavailable).connection(ok("too late"));
        status(server, 503, -1, 3);
        server = new ScriptedServer().connection(
                reply("HTTP/1.1 401 Unauthorized\r\nContent-Length: 2\r\n\r\n{}"));
        status(server, 401, -1, 1);
        server = new ScriptedServer().connection(
                reply("HTTP/1.1 429 Too Many Requests\r\nRetry-After: 37\r\n\r\n"));
        status(server, 429, 37, 1);
        server = new ScriptedServer().connection(reply("HTTP/1.1 302 Found\r\nLocation: /b\r\n\r\n"));
        status(server, 302, -1, 1);

        // A refused certificate is final.
        server = new ScriptedServer();
        server.refusal = new ServerCheckException("not trusted");
        try {
            client(server).get("/a", "", new Body());
            check(false, "refused");
        } catch (ServerCheckException e) {
            check(server.dials == 1, "not retried");
        }

        // No connection at all is said plainly, and what happened is kept.
        server = new ScriptedServer();
        server.refusal = new IOException("Error in socket::open()");
        http = client(server);
        try {
            http.get("/a", "", new Body());
            check(false, "unreachable");
        } catch (NoConnectionException e) {
            equal("No connection", e.getMessage(), "message");
            equal("api.are.na: Error in socket::open()", NoConnectionException.latest(), "reason");
            check(server.dials == HttpClient.ATTEMPTS && http.replies() == 0, "retried first");
        }

        // Replies are counted; a refusal is not one that shows anything new.
        server = new ScriptedServer().connection(ok("a"), ok("b"),
                reply("HTTP/1.1 404 Gone\r\nContent-Length: 0\r\n\r\n"));
        http = client(server);
        http.get("/a", "", new Body());
        http.get("/b", "", new Body());
        check(http.replies() == 2, "two replies");
        try {
            http.get("/c", "", new Body());
            check(false, "404");
        } catch (HttpStatusException e) {
            check(http.replies() == 2, "no reply counted for an error");
        }

        // A handler that fails with an unchecked exception costs the connection.
        server = new ScriptedServer().connection(ok("x")).connection(ok("y"));
        http = client(server);
        try {
            http.get("/a", "", new ResponseHandler() {
                public void handle(HttpResponse response) {
                    throw new IllegalStateException();
                }
            });
            check(false, "propagates");
        } catch (IllegalStateException e) {
            check(server.closed == 1 && server.dials == 1, "dropped, not retried");
        }

        // abort() ends a wait between tries at once.
        server = new ScriptedServer();
        final HttpClient slow = new HttpClient("api.are.na", server, 60000);
        new Thread() {
            public void run() {
                pause(200);
                slow.abort();
            }
        }.start();
        long start = System.currentTimeMillis();
        try {
            slow.get("/a", "", new Body());
            check(false, "aborted");
        } catch (IOException e) {
            equal("Stopped", e.getMessage(), "abort message");
        }
        check(System.currentTimeMillis() - start < 5000, "abort is prompt");
    }

    private static void status(ScriptedServer server, int status, int retryAfter, int dials)
            throws IOException {
        Body body = new Body();
        try {
            client(server).get("/a", "", body);
            check(false, "status " + status);
        } catch (HttpStatusException e) {
            check(e.status == status && e.retryAfter == retryAfter, "status " + e.status);
            check(server.dials == dials && body.calls == 0 && server.closed == dials,
                    "dials for " + status + ": " + server.dials);
        }
    }

    // ---- stalls ----

    /** Gives out a few bytes and then blocks until closed. */
    private static final class Silent implements Transport {
        private boolean closed;
        int bytes = 3;

        public void open(String host, int port) {
        }

        public InputStream openInputStream() {
            return new InputStream() {
                public int read() throws IOException {
                    synchronized (Silent.this) {
                        if (bytes > 0) {
                            bytes--;
                            return 1;
                        }
                        while (!closed) {
                            try {
                                Silent.this.wait();
                            } catch (InterruptedException e) {
                                throw new IOException(e);
                            }
                        }
                        // Some sockets report the end, others an error.
                        return -1;
                    }
                }
            };
        }

        public OutputStream openOutputStream() {
            return new ByteArrayOutputStream();
        }

        public synchronized void close() {
            closed = true;
            notifyAll();
        }

        synchronized boolean isClosed() {
            return closed;
        }
    }

    private static void stalls() throws Exception {
        Silent silent = new Silent();
        StallGuard guard = new StallGuard(silent, 400);
        guard.open("x", 443);
        InputStream in = guard.openInputStream();
        for (int i = 0; i < 3; i++) {
            pause(200);
            check(in.read() == 1, "slow but moving");
        }
        long start = System.currentTimeMillis();
        try {
            in.read();
            check(false, "stall");
        } catch (IOException e) {
            equal("Connection stalled", e.getMessage(), "stall message");
        }
        long waited = System.currentTimeMillis() - start;
        check(waited >= 300 && waited < 3000, "waited " + waited);
        guard.close();

        // Silence is fine while no reply is expected.
        silent = new Silent();
        guard = new StallGuard(silent, 200);
        guard.open("x", 443);
        guard.watch(false);
        pause(500);
        check(!silent.isClosed(), "idle connection left open");
        guard.watch(true);
        pause(500);
        check(silent.isClosed(), "closed once a reply is due");
        guard.close();
    }

    private static void pause(int milliseconds) {
        try {
            Thread.sleep(milliseconds);
        } catch (InterruptedException e) {
            throw new AssertionError(e);
        }
    }
}
