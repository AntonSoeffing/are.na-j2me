package arena.api;

import java.io.IOException;

/**
 * An address a server gave out, taken apart for a request. Only HTTPS on the
 * usual port is accepted.
 */
public final class Address {
    private static final String SCHEME = "https://";

    private Address() {
    }

    /** The server to connect to. */
    public static String host(String url) throws IOException {
        int slash = url.indexOf('/', SCHEME.length());
        if (!url.startsWith(SCHEME) || slash < 0) {
            throw unusable();
        }
        String host = url.substring(SCHEME.length(), slash);
        if (host.length() == 0) {
            throw unusable();
        }
        for (int i = 0; i < host.length(); i++) {
            char c = host.charAt(i);
            if (c <= ' ' || c >= 127 || c == ':' || c == '@' || c == '?' || c == '#') {
                throw unusable();
            }
        }
        return host;
    }

    /** Path and query, exactly as given. */
    public static String path(String url) throws IOException {
        String path = url.substring(SCHEME.length() + host(url).length());
        for (int i = 0; i < path.length(); i++) {
            // Nothing that could change the request around it.
            if (path.charAt(i) <= ' ' || path.charAt(i) >= 127) {
                throw unusable();
            }
        }
        return path;
    }

    private static IOException unusable() {
        return new IOException("Unusable address");
    }
}
