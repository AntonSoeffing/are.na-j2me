package arena.capture;

/** The phone's microphone and speaker. */
public interface Sound {
    /** A new, unstarted Recorder for each use. */
    Recorder newRecorder();

    /**
     * Starts playing a WAV file.
     *
     * @param ended run once it has played to its end, or broken off
     */
    Playback play(byte[] wav, Runnable ended) throws Exception;
}
