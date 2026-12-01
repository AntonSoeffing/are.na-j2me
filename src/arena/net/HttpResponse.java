package arena.net;

import java.io.InputStream;

/** A successful response, as handed to a ResponseHandler. */
public final class HttpResponse {
    public final int status;
    /** The length of body(), or -1 if it is not known beforehand. */
    public final int length;
    private final InputStream body;

    HttpResponse(int status, int length, InputStream body) {
        this.status = status;
        this.length = length;
        this.body = body;
    }

    /** The body with chunking and compression removed. */
    public InputStream body() {
        return body;
    }
}
