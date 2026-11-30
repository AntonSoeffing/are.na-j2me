package arena.capture;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.microedition.media.Manager;
import javax.microedition.media.MediaException;
import javax.microedition.media.Player;
import javax.microedition.media.PlayerListener;
import javax.microedition.media.control.RecordControl;

/** Recording and playing through the Mobile Media API. */
public final class MmapiSound implements Sound {
    /*
     * The W910i makes 8000 Hz, 16 bit, mono of this, and refuses a request that
     * names those (seen 2026-11-30).
     */
    private static final String SOURCE = "capture://audio?encoding=pcm";

    public Recorder newRecorder() {
        return new MmapiRecorder();
    }

    public Playback play(byte[] wav, final Runnable ended) throws Exception {
        final Player player = Manager.createPlayer(new ByteArrayInputStream(wav), "audio/x-wav");
        boolean started = false;
        try {
            player.addPlayerListener(new PlayerListener() {
                public void playerUpdate(Player p, String event, Object data) {
                    if (END_OF_MEDIA.equals(event) || ERROR.equals(event)) {
                        ended.run();
                    }
                }
            });
            player.start();
            started = true;
        } finally {
            if (!started) {
                player.close();
            }
        }
        return new Playback() {
            public void stop() {
                player.close();
            }
        };
    }

    private static final class MmapiRecorder implements Recorder {
        private Player player;
        private RecordControl control;
        private ByteArrayOutputStream recorded;

        public void start() throws IOException, MediaException {
            player = Manager.createPlayer(SOURCE);
            player.realize();
            control = (RecordControl) player.getControl("RecordControl");
            if (control == null) {
                throw new MediaException("This phone cannot record");
            }
            recorded = new ByteArrayOutputStream();
            control.setRecordStream(recorded);
            control.startRecord();
            player.start();
        }

        public byte[] stop() throws Exception {
            // Completes the file, which stopping alone does not.
            control.commit();
            byte[] wav = recorded.toByteArray();
            close();
            return wav;
        }

        public void close() {
            if (player != null) {
                player.close();
                player = null;
            }
            control = null;
            recorded = null;
        }
    }
}
