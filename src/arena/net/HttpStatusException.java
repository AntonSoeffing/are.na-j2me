package arena.net;

import java.io.IOException;

/** The server answered, with a status other than 2xx. */
public final class HttpStatusException extends IOException {
    public final int status;
    /** Seconds the server asks us to wait, or -1. */
    public final int retryAfter;

    public HttpStatusException(int status, int retryAfter) {
        super("HTTP " + status);
        this.status = status;
        this.retryAfter = retryAfter;
    }
}
