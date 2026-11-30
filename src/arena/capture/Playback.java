package arena.capture;

/** Sound being played. */
public interface Playback {
    /** Never throws; may be called more than once. */
    void stop();
}
