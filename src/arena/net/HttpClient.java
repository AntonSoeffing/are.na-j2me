package arena.net;

import arena.tls.ServerCheckException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * HTTP/1.1 to one host over a connection that is kept open between requests.
 *
 * A failed request is tried up to ATTEMPTS times on new connections. If it
 * failed on a connection that had been idle, which the server may simply have
 * dropped, one more try is free. A refused server certificate and a 4xx reply
 * are not retried.
 *
 * A request that is not repeatable is only tried again while nothing of it has
 * been sent. After that a missing reply is an UnconfirmedException, and a 5xx
 * reply is passed on at once.
 *
 * One thread makes requests; abort() may be called from another.
 */
public final class HttpClient {
    public static final int ATTEMPTS = 3;

    private static final int PORT = 443;
    private static final int MAX_HEADER_LINE = 1024;
    private static final int MAX_HEADERS = 100;
    /* More unread body than this and a new connection is cheaper. */
    private static final int MAX_DRAIN = 32 * 1024;
    private static final int CHUNK = 4096;
    private static final int MAX_DETAIL = 512;
    /*
     * The socket may take a body faster than the network sends it. Allow for
     * this many bytes per second when waiting for the reply to an upload.
     */
    private static final int SLOWEST_UPLOAD = 4000;

    private final String host;
    private final Dialer dialer;
    private final int retryDelay;

    private Link link;
    private HttpInput input;
    private boolean aborted;
    /* When the connection last carried something. */
    private volatile long used;
    /* Set once any of the current try has been written. */
    private boolean written;
    private volatile int replies;

    /** @param retryDelay milliseconds before the second try; doubled for the third */
    public HttpClient(String host, Dialer dialer, int retryDelay) {
        this.host = host;
        this.dialer = dialer;
        this.retryDelay = retryDelay;
    }

    public String host() {
        return host;
    }

    /**
     * @param path    absolute path with query, already URL-encoded
     * @param headers further header lines, each ending in CR LF
     */
    public void get(String path, String headers, ResponseHandler handler) throws IOException {
        send("GET", path, headers, null, true, null, handler);
    }

    /**
     * @param body       null for a request without one
     * @param repeatable whether the server may safely receive this twice
     * @param progress   may be null
     */
    public void send(String method, String path, String headers, RequestBody body,
            boolean repeatable, SendProgress progress, ResponseHandler handler)
            throws IOException {
        String head = method + " " + path + " HTTP/1.1\r\nHost: " + host + "\r\n" + headers
                + (body == null ? "" : "Content-Length: " + body.length() + "\r\n") + "\r\n";
        byte[] bytes = head.getBytes();
        int failures = 0;
        while (true) {
            checkAborted();
            boolean reused = link != null;
            written = false;
            try {
                exchange(bytes, body, progress, handler);
                return;
            } catch (ServerCheckException e) {
                throw e;
            } catch (HttpStatusException e) {
                if (e.status < 500 || !repeatable || ++failures >= ATTEMPTS) {
                    throw e;
                }
            } catch (IOException e) {
                if (written && !repeatable) {
                    throw new UnconfirmedException(
                            e.getMessage() == null ? e.toString() : e.getMessage());
                }
                checkAborted();
                if (reused) {
                    continue;
                }
                if (++failures >= ATTEMPTS) {
                    throw e;
                }
            }
            pause(retryDelay << (failures - 1));
        }
    }

    /** Opens the connection now, so that the next request need not wait for it. */
    public void open() throws IOException {
        checkAborted();
        if (link == null) {
            boolean opened = false;
            try {
                connect();
                link.expectTraffic(false);
                used = System.currentTimeMillis();
                opened = true;
            } finally {
                if (!opened) {
                    drop();
                }
            }
        }
    }

    /** Whether a connection is open, as far as we know. */
    public synchronized boolean isOpen() {
        return link != null;
    }

    /** Successful replies so far; a rise shows that the network works. */
    public int replies() {
        return replies;
    }

    /** Milliseconds since the open connection last carried something. */
    public long idleTime() {
        return System.currentTimeMillis() - used;
    }

    /** Closes the connection; a later request opens a new one. */
    public void close() {
        drop();
    }

    /** Fails the request in progress, if any, and every later one. */
    public void abort() {
        Link current;
        synchronized (this) {
            aborted = true;
            current = link;
            notifyAll();
        }
        if (current != null) {
            current.close();
        }
    }

    /* One try. The connection survives it only if it can carry another request. */
    private void exchange(byte[] head, RequestBody body, SendProgress progress,
            ResponseHandler handler) throws IOException {
        boolean keep = false;
        try {
            if (link == null) {
                connect();
            }
            link.expectTraffic(true);
            OutputStream out = link.output();
            written = true;
            out.write(head, 0, head.length);
            if (body != null) {
                copy(body, out, progress);
            }
            out.flush();
            if (body != null) {
                link.allowDelay((int) (body.length() * 1000L / SLOWEST_UPLOAD));
            }
            keep = receive(handler);
            replies++;
            if (keep) {
                link.expectTraffic(false);
                used = System.currentTimeMillis();
            }
        } finally {
            if (!keep) {
                drop();
            }
        }
    }

    private void copy(RequestBody body, OutputStream out, SendProgress progress)
            throws IOException {
        int total = body.length();
        byte[] buffer = new byte[Math.max(Math.min(total, CHUNK), 1)];
        InputStream in = body.open();
        try {
            int done = 0;
            if (progress != null) {
                progress.sent(0, total);
            }
            while (done < total) {
                int n = in.read(buffer, 0, Math.min(buffer.length, total - done));
                if (n < 0) {
                    throw new IOException("Body is shorter than it said");
                }
                checkAborted();
                out.write(buffer, 0, n);
                done += n;
                if (progress != null) {
                    progress.sent(done, total);
                }
            }
        } finally {
            in.close();
        }
    }

    private void connect() throws IOException {
        Link fresh;
        try {
            fresh = dialer.dial(host, PORT);
        } catch (ServerCheckException e) {
            throw e;
        } catch (IOException e) {
            throw new NoConnectionException(host, e);
        }
        synchronized (this) {
            link = fresh;
        }
        // abort() may have run while we were connecting.
        checkAborted();
        input = new HttpInput(fresh.input());
    }

    /** @return whether the connection can be used again */
    private boolean receive(ResponseHandler handler) throws IOException {
        int status;
        boolean close;
        boolean chunked;
        boolean gzip;
        int length;
        int retryAfter;
        do {
            String line = input.readLine(MAX_HEADER_LINE);
            if (!line.startsWith("HTTP/1.") || line.length() < 12) {
                throw new IOException("Not an HTTP reply");
            }
            status = number(line.substring(9, 12));
            close = line.charAt(7) == '0';
            chunked = false;
            gzip = false;
            length = -1;
            retryAfter = -1;
            int count = 0;
            for (line = input.readLine(MAX_HEADER_LINE); line.length() > 0;
                    line = input.readLine(MAX_HEADER_LINE)) {
                if (++count > MAX_HEADERS) {
                    throw new IOException("Too many headers");
                }
                int colon = line.indexOf(':');
                if (colon < 0) {
                    continue;
                }
                String name = line.substring(0, colon).trim().toLowerCase();
                String value = line.substring(colon + 1).trim().toLowerCase();
                if (name.equals("content-length")) {
                    length = number(value);
                } else if (name.equals("transfer-encoding")) {
                    if (!value.equals("chunked")) {
                        throw new IOException("Unknown transfer encoding");
                    }
                    chunked = true;
                } else if (name.equals("content-encoding")) {
                    if (value.equals("gzip")) {
                        gzip = true;
                    } else if (!value.equals("identity")) {
                        throw new IOException("Unknown content encoding");
                    }
                } else if (name.equals("connection")) {
                    close = value.indexOf("close") >= 0;
                } else if (name.equals("retry-after")) {
                    try {
                        retryAfter = Integer.parseInt(value);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        } while (status < 200);

        if (status >= 300) {
            // Of the bodies of errors only one is of use, and the connection goes
            // with all of them.
            String detail = status == 422 && !gzip ? start(new BodyStream(input,
                    chunked ? BodyStream.CHUNKED : length < 0 ? BodyStream.UNTIL_CLOSE : length))
                    : "";
            throw new HttpStatusException(status, retryAfter, detail);
        }
        if (status == 204) {
            length = 0;
        } else if (chunked) {
            length = BodyStream.CHUNKED;
        } else if (length < 0) {
            length = BodyStream.UNTIL_CLOSE;
            close = true;
        }
        BodyStream body = new BodyStream(input, length);
        InputStream decoded = gzip && length != 0
                ? (InputStream) new GzipInputStream(body) : body;
        handler.handle(new HttpResponse(status,
                !gzip && length >= 0 ? length : -1, decoded));
        return !close && drain(body);
    }

    /* The first characters of an error's body, as far as they can be had. */
    private static String start(InputStream body) {
        byte[] bytes = new byte[MAX_DETAIL];
        int length = 0;
        try {
            while (length < bytes.length) {
                int n = body.read(bytes, length, bytes.length - length);
                if (n < 0) {
                    break;
                }
                length += n;
            }
        } catch (IOException ignored) {
            // The status has arrived, which is the part that counts.
        }
        // Byte for byte: the phone throws on text that ends within a character.
        char[] chars = new char[length];
        for (int i = 0; i < length; i++) {
            chars[i] = (char) (bytes[i] & 255);
        }
        return new String(chars);
    }

    /* Reads what the handler left. Its result stands even if this fails. */
    private static boolean drain(InputStream body) {
        byte[] scratch = new byte[256];
        int left = MAX_DRAIN;
        try {
            while (left > 0) {
                int n = body.read(scratch, 0, scratch.length);
                if (n < 0) {
                    return true;
                }
                left -= n;
            }
        } catch (IOException ignored) {
        }
        return false;
    }

    private static int number(String s) throws IOException {
        try {
            int n = Integer.parseInt(s);
            if (n >= 0) {
                return n;
            }
        } catch (NumberFormatException ignored) {
        }
        throw new IOException("Bad number in reply");
    }

    private void drop() {
        Link old;
        synchronized (this) {
            old = link;
            link = null;
        }
        input = null;
        if (old != null) {
            old.close();
        }
    }

    private synchronized void checkAborted() throws IOException {
        if (aborted) {
            throw new IOException("Stopped");
        }
    }

    private void pause(int milliseconds) throws IOException {
        synchronized (this) {
            if (!aborted && milliseconds > 0) {
                try {
                    wait(milliseconds);
                } catch (InterruptedException e) {
                    throw new IOException("Interrupted");
                }
            }
        }
        checkAborted();
    }
}
