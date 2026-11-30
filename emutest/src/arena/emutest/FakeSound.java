package arena.emutest;

import arena.capture.Playback;
import arena.capture.Recorder;
import arena.capture.Sound;

/** A microphone that hears silence, and a speaker that notes what it is given. */
final class FakeSound implements Sound {
    /* One second at 8000 Hz, 16 bits, one channel. */
    static final int SAMPLES = 8000;

    volatile int started;
    volatile int stopped;
    volatile int closed;
    volatile boolean refuse;
    /* How long starting takes, in milliseconds. */
    volatile int delay;
    /* The length of the last file played, and what ends its playing. */
    volatile int played = -1;
    volatile Runnable ended;
    volatile int silenced;

    public Recorder newRecorder() {
        return new Recorder() {
            public void start() throws Exception {
                if (refuse) {
                    throw new SecurityException();
                }
                Thread.sleep(delay);
                started++;
            }

            public byte[] stop() {
                stopped++;
                return wav();
            }

            public void close() {
                closed++;
            }
        };
    }

    public Playback play(byte[] wav, Runnable end) {
        played = wav.length;
        ended = end;
        return new Playback() {
            public void stop() {
                silenced++;
            }
        };
    }

    static byte[] wav() {
        byte[] file = new byte[44 + 2 * SAMPLES];
        byte[] header = FakeAreNa.unhex("52494646a43e000057415645666d742010000000"
                + "01000100401f0000803e0000020010006461746180" + "3e0000");
        System.arraycopy(header, 0, file, 0, header.length);
        return file;
    }
}
