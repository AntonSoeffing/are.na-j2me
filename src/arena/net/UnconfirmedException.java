package arena.net;

import java.io.IOException;

/**
 * A request that must not be repeated was at least partly sent and no reply
 * came, so the server may or may not have acted on it.
 */
public final class UnconfirmedException extends IOException {
    public UnconfirmedException(String cause) {
        super("No reply: " + cause);
    }
}
