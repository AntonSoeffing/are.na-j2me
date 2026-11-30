package arena.capture;

/**
 * One recording: start, then stop to get it. Starting can wait on a permission
 * prompt, so neither belongs on the UI thread.
 */
public interface Recorder {
    void start() throws Exception;

    /** What was recorded, as the phone made it: a WAV file. */
    byte[] stop() throws Exception;

    /** Never throws; gives up a recording not yet stopped. */
    void close();
}
