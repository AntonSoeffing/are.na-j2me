package arena.tls;

import java.io.IOException;

/** The server could not prove that it is the host we asked for. */
public final class ServerCheckException extends IOException {
    public ServerCheckException(String message) {
        super(message);
    }
}
