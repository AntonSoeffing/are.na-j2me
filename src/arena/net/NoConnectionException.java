package arena.net;

import java.io.IOException;

/**
 * No connection to a server could be made, most often because there is no
 * network. What the phone said about it is of little use on a screen, so it is
 * kept aside, to be read off the About screen should this not be the reason.
 */
public final class NoConnectionException extends IOException {
    private static volatile String latest;

    NoConnectionException(String host, IOException cause) {
        super("No connection");
        latest = host + ": "
                + (cause.getMessage() == null ? cause.toString() : cause.getMessage());
    }

    /** The server and reason of the last such failure, or null. */
    public static String latest() {
        return latest;
    }
}
