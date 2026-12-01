package arena.api;

import java.io.IOException;

/** Where one file is to be uploaded, as the presign request answered. */
public final class Upload {
    /* Where an uploaded file is named in the request that creates its block. */
    private static final String TEMP_BUCKET = "https://s3.amazonaws.com/arena_images-temp/";

    /** The address to PUT the bytes to. It is good for an hour. */
    public final String url;
    public final String key;

    public Upload(String url, String key) {
        this.url = url;
        this.key = key;
    }

    /** The server to connect to. */
    public String host() throws IOException {
        return Address.host(url);
    }

    /** Path and query, exactly as signed. */
    public String path() throws IOException {
        return Address.path(url);
    }

    /** The URL by which Are.na is told about the uploaded file. */
    public String blockValue() {
        return TEMP_BUCKET + key;
    }
}
