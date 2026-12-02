package arena.app;

import arena.capture.Recorder;
import arena.media.Wav;
import arena.store.Item;
import arena.ui.Keys;
import arena.ui.Screen;
import arena.ui.Text;
import arena.ui.Theme;
import javax.microedition.lcdui.Graphics;

/**
 * Records while the centre key is held, like a walkie-talkie. If the phone asks
 * for permission first, the key cannot stay down, so the recording then runs
 * until the key is pressed. Everything done with the recorder happens on one
 * thread per recording.
 */
final class VoiceScreen extends Screen {
    private static final int IDLE = 0;
    private static final int STARTING = 1;
    private static final int RECORDING = 2;
    private static final int SAVING = 3;

    /* The longest recording, which keeps it within the phone's memory. */
    private static final int LONGEST = 120000;
    /* Anything shorter is taken for a key pressed, not held. */
    private static final int SHORTEST = 700;
    private static final String HOLD = "Hold the centre key while you speak.";

    /* One recorder at a time, also across screens. */
    private static final Object HARDWARE = new Object();

    private final Flow flow;
    private int state = IDLE;
    /* What the recording thread is asked to do. */
    private boolean stop;
    private boolean cancel;
    /*
     * Something covered the screen while starting, such as a permission
     * question. The key is not held then, and only a press stops.
     */
    private boolean latched;
    private boolean gone;
    private long since;
    /* Why there is no recording, or null. */
    private String message;

    VoiceScreen(Flow flow) {
        this.flow = flow;
    }

    public String title() {
        return "Voice";
    }

    protected String badge() {
        return flow.app.sendBadge();
    }

    protected synchronized String rightLabel() {
        return state == IDLE ? "Back" : state == SAVING ? null : "Cancel";
    }

    protected synchronized void paint(Graphics g, int width, int height) {
        int room = width - 2 * Theme.MARGIN;
        int y = height / 4;
        g.setFont(Theme.BOLD);
        if (state == RECORDING) {
            g.setColor(Theme.PRIVATE);
            g.fillArc(Theme.MARGIN, y + (Theme.BOLD.getHeight() - 10) / 2, 10, 10, 0, 360);
            g.setColor(Theme.TEXT);
            g.drawString("Recording " + time((int) (System.currentTimeMillis() - since)),
                    Theme.MARGIN + 16, y, Graphics.TOP | Graphics.LEFT);
            g.setFont(Theme.SMALL);
            g.setColor(Theme.MUTED);
            String how = latched ? "Press the centre key to stop." : "Release to stop.";
            Text.paragraph(g, how + " At most " + time(LONGEST) + ".", Theme.MARGIN,
                    y + 2 * Theme.BOLD.getHeight(), room);
            return;
        }
        g.setColor(Theme.TEXT);
        String text = state == STARTING ? "Starting..." : state == SAVING ? "Saving..." : HOLD;
        y = Text.paragraph(g, text, Theme.MARGIN, y, room);
        if (state == IDLE && message != null) {
            g.setFont(Theme.SMALL);
            g.setColor(Theme.MUTED);
            Text.paragraph(g, message, Theme.MARGIN, y + Theme.SMALL.getHeight(), room);
        }
    }

    protected synchronized void shown() {
        gone = false;
    }

    protected synchronized void covered() {
        if (state == STARTING) {
            latched = true;
        } else if (state == RECORDING) {
            // A call, perhaps: what has been said is kept.
            stop = true;
            notifyAll();
        }
    }

    protected synchronized void left() {
        gone = true;
        cancel = true;
        notifyAll();
    }

    protected boolean key(int key) {
        synchronized (this) {
            if (key == Keys.SELECT) {
                if (state == IDLE) {
                    begin();
                } else {
                    // The release can get lost, so pressing again stops as well.
                    stop = true;
                    notifyAll();
                }
                return true;
            }
            if (state == IDLE) {
                return false;
            }
            if (key == Keys.SOFT_RIGHT || key == Keys.CLEAR) {
                cancel = true;
                notifyAll();
                return true;
            }
            // The camera key waits until the recording is over.
            return key == Keys.CAMERA;
        }
    }

    protected synchronized void released(int key) {
        // After a question, the release may be that of the key that answered it.
        if (key == Keys.SELECT && state != IDLE && !latched) {
            stop = true;
            notifyAll();
        }
    }

    /* Call while synchronized. */
    private void begin() {
        state = STARTING;
        stop = false;
        cancel = false;
        latched = false;
        message = null;
        new Thread() {
            public void run() {
                Item item = null;
                String failure = null;
                synchronized (HARDWARE) {
                    Recorder recorder = null;
                    try {
                        // A long recording needs much memory.
                        flow.makeRoom();
                        recorder = flow.sound.newRecorder();
                        item = record(recorder);
                    } catch (Refusal e) {
                        failure = e.getMessage();
                    } catch (SecurityException e) {
                        failure = "Recording was not allowed";
                    } catch (OutOfMemoryError e) {
                        failure = "Not enough memory for this recording";
                    } catch (Throwable e) {
                        failure = "No recording: " + e.getMessage();
                    } finally {
                        if (recorder != null) {
                            recorder.close();
                        }
                    }
                }
                boolean stayed;
                synchronized (VoiceScreen.this) {
                    state = IDLE;
                    message = failure;
                    stayed = !gone;
                }
                if (item != null && stayed) {
                    try {
                        flow.recorded(VoiceScreen.this, item);
                    } catch (Throwable e) {
                        // It is kept in the outbox all the same.
                        synchronized (VoiceScreen.this) {
                            message = "Saved to the outbox, but: " + e;
                        }
                    }
                }
                flow.ui.repaint();
            }
        }.start();
    }

    /* @return the new draft, or null if the recording was cancelled */
    private Item record(Recorder recorder) throws Exception {
        synchronized (this) {
            if (cancel) {
                return null;
            }
        }
        flow.ui.repaint();
        recorder.start();
        synchronized (this) {
            if (cancel) {
                return null;
            }
            if (stop) {
                throw new Refusal("It had not started yet. Wait for \"Recording\".");
            }
            state = RECORDING;
            since = System.currentTimeMillis();
            long length = 0;
            while (!stop && !cancel && length < LONGEST) {
                flow.ui.repaint();
                wait(250);
                length = System.currentTimeMillis() - since;
            }
            if (cancel) {
                return null;
            }
            if (length < SHORTEST) {
                throw new Refusal("That was too short.");
            }
            state = SAVING;
        }
        flow.ui.repaint();
        byte[] wav = recorder.stop();
        if (Wav.parse(wav) == null) {
            throw new Refusal("The phone recorded in a format that cannot be sent.");
        }
        // Saved at once: the app can be closed without warning.
        return flow.app.addVoice(wav);
    }

    static String time(int milliseconds) {
        int seconds = (milliseconds + 500) / 1000;
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }

    /* Why there is no recording, in words for the user. */
    private static final class Refusal extends Exception {
        Refusal(String why) {
            super(why);
        }
    }
}
