package arena.api;

import java.io.IOException;

/** Where one file is to be uploaded, as the presign request answered. */
public final class Upload {
    private static final String SCHEME = "https://";
    /* Where an uploaded file is named in the request that creates its block. */
    private static final String TEMP_BUCKET = "https://s3.amazonaws.com/arena_images-temp/";

    /** The address to PUT the bytes to. It is good for an hour. */
    public final String url;
    public final String key;

    public Upload(String url, String key) {
        this.url = url;
        this.key = key;
    }

    /** The server to connect to. Only HTTPS on the usual port is accepted. */
    public String host() throws IOException {
        int slash = url.indexOf('/', SCHEME.length());
        if (!url.startsWith(SCHEME) || slash < 0) {
            throw new IOException("Unusable upload address");
        }
        String host = url.substring(SCHEME.length(), slash);
        if (host.length() == 0 || host.indexOf(':') >= 0 || host.indexOf('@') >= 0) {
            throw new IOException("Unusable upload address");
        }
        return host;
    }

    /** Path and query, exactly as signed. */
    public String path() throws IOException {
        String path = url.substring(SCHEME.length() + host().length());
        for (int i = 0; i < path.length(); i++) {
            // Nothing that could change the request around it.
            if (path.charAt(i) <= ' ' || path.charAt(i) >= 127) {
                throw new IOException("Unusable upload address");
            }
        }
        return path;
    }

    /** The URL by which Are.na is told about the uploaded file. */
    public String blockValue() {
        return TEMP_BUCKET + key;
    }
}
