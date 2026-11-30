package arena.net;

import arena.tls.ServerCheckException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * HTTP/1.1 to one host over a connection that is kept open between requests.
 * Only GET so far, so every request is safe to send again.
 *
 * A failed request is tried up to ATTEMPTS times on new connections. If it
 * failed on a connection that had been idle, which the server may simply have
 * dropped, one more try is free. A refused server certificate and a 4xx reply
 * are not retried.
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

    private final String host;
    private final Dialer dialer;
    private final int retryDelay;

    private Link link;
    private HttpInput input;
    private boolean aborted;

    /** @param retryDelay milliseconds before the second try; doubled for the third */
    public HttpClient(String host, Dialer dialer, int retryDelay) {
        this.host = host;
        this.dialer = dialer;
        this.retryDelay = retryDelay;
    }

    /**
     * @param path    absolute path with query, already URL-encoded
     * @param headers further header lines, each ending in CR LF
     */
    public void get(String path, String headers, ResponseHandler handler) throws IOException {
        String request = "GET " + path + " HTTP/1.1\r\nHost: " + host + "\r\n"
                + headers + "\r\n";
        byte[] bytes = request.getBytes();
        int failures = 0;
        while (true) {
            checkAborted();
            boolean reused = link != null;
            try {
                exchange(bytes, handler);
                return;
            } catch (ServerCheckException e) {
                throw e;
            } catch (HttpStatusException e) {
                if (e.status < 500 || ++failures >= ATTEMPTS) {
                    throw e;
                }
            } catch (IOException e) {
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
    private void exchange(byte[] request, ResponseHandler handler) throws IOException {
        boolean keep = false;
        try {
            if (link == null) {
                connect();
            }
            link.expectTraffic(true);
            OutputStream out = link.output();
            out.write(request, 0, request.length);
            out.flush();
            keep = receive(handler);
            if (keep) {
                link.expectTraffic(false);
            }
        } finally {
            if (!keep) {
                drop();
            }
        }
    }

    private void connect() throws IOException {
        Link fresh = dialer.dial(host, PORT);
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
            // The body of an error is of no use, so the connection goes with it.
            throw new HttpStatusException(status, retryAfter);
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
        InputStream decoded = gzip && status != 204
                ? (InputStream) new GzipInputStream(body) : body;
        handler.handle(new HttpResponse(status, decoded));
        return !close && drain(body);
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
