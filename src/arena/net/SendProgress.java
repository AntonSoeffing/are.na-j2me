package arena.net;

/** Told how much of a request body has been handed to the connection. */
public interface SendProgress {
    /** Starts again from 0 if the request is sent again. */
    void sent(int bytes, int total);
}
