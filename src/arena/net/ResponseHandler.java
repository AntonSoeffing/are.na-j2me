package arena.net;

import java.io.IOException;

/** Consumes a response while it arrives. */
public interface ResponseHandler {
    /**
     * Called for a 2xx response. If the connection fails part way, the request
     * is sent again and this is called again, so start from nothing each time.
     */
    void handle(HttpResponse response) throws IOException;
}
