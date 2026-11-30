package arena.net;

import java.io.InputStream;

/** A successful response, as handed to a ResponseHandler. */
public final class HttpResponse {
    public final int status;
    private final InputStream body;

    HttpResponse(int status, InputStream body) {
        this.status = status;
        this.body = body;
    }

    /** The body with chunking and compression removed. */
    public InputStream body() {
        return body;
    }
}
