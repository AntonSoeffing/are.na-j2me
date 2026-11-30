package arena.probe;

import arena.media.Wav;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;
import javax.microedition.lcdui.Form;
import javax.microedition.media.Manager;
import javax.microedition.media.Player;
import javax.microedition.media.control.RecordControl;

/**
 * Asks the phone to record in one way after another and keeps what it
 * makes in the "other" folder, to be looked at on a PC: a header can name a
 * rate that the sound in the file does not have.
 */
final class RecordTest implements Runnable {
    /* What follows "capture://audio?". All five parameters at once were refused. */
    private static final String[] REQUESTS = {
        "encoding=pcm",
        "encoding=pcm&rate=8000",
        "encoding=pcm&rate=16000",
        "encoding=pcm&rate=22050",
        "encoding=pcm&rate=44100",
        "encoding=pcm&bits=16",
        "rate=16000"};
    private static final int MILLISECONDS = 4000;
    private static final String FOLDER = "file:///c:/other/";

    private final Form form;
    private final Runnable finished;

    RecordTest(Form form, Runnable finished) {
        this.form = form;
        this.finished = finished;
    }

    public void run() {
        try {
            form.deleteAll();
            line("audio.encodings: " + System.getProperty("audio.encodings"));
            line("Say the same words, with some s sounds, each time it says SPEAK.");
            Thread.sleep(4000);
            for (int i = 0; i < REQUESTS.length; i++) {
                record(REQUESTS[i], "arena-rec-" + i + ".wav");
            }
            line("done");
        } catch (Throwable e) {
            line("STOPPED " + e);
        } finally {
            finished.run();
        }
    }

    private void record(String how, String name) {
        line("- " + name + ": " + how);
        Player player = null;
        try {
            player = Manager.createPlayer("capture://audio?" + how);
            player.realize();
            RecordControl control = (RecordControl) player.getControl("RecordControl");
            ByteArrayOutputStream recorded = new ByteArrayOutputStream();
            control.setRecordStream(recorded);
            control.startRecord();
            player.start();
            line("SPEAK");
            Thread.sleep(MILLISECONDS);
            control.commit();
            player.close();
            player = null;
            byte[] bytes = recorded.toByteArray();
            Wav wav = Wav.parse(bytes);
            line(wav == null ? "not WAV, " + bytes.length + " bytes"
                    : wav.rate + " Hz, " + wav.channels + " ch, " + wav.bits + " bit, "
                            + wav.millis() + " ms, " + bytes.length + " bytes");
            save(name, bytes);
        } catch (Throwable e) {
            // The message repeats the request, which is long.
            line("FAILED " + e.getClass().getName());
        } finally {
            if (player != null) {
                player.close();
            }
        }
    }

    private void save(String name, byte[] bytes) {
        FileConnection file = null;
        try {
            file = (FileConnection) Connector.open(FOLDER + name, Connector.READ_WRITE);
            if (file.exists()) {
                file.delete();
            }
            file.create();
            OutputStream out = file.openOutputStream();
            try {
                out.write(bytes);
            } finally {
                out.close();
            }
        } catch (Throwable e) {
            line("not saved: " + e.getMessage());
        } finally {
            if (file != null) {
                try {
                    file.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void line(String s) {
        System.out.println(s);
        form.append(s + "\n");
    }
}
