package arena.app;

import arena.capture.Playback;
import arena.media.Wav;
import arena.store.Item;
import arena.ui.Text;
import arena.ui.Theme;
import javax.microedition.lcdui.Graphics;

/** A recording: how long it is, and a way to hear it. */
final class VoiceReviewScreen extends ReviewScreen {
    private boolean loading;
    private volatile String length = "";
    private volatile String format = "";
    private volatile String notice;
    /* Set while starting or playing; the number tells one start from the next. */
    private boolean active;
    private int run;
    private Playback playback;

    VoiceReviewScreen(Flow flow, Item item, int origin) {
        super(flow, item, origin);
    }

    public String title() {
        return "Voice";
    }

    protected String againLabel() {
        return "Re-record";
    }

    protected void again() {
        flow.recordAgain(this, item);
    }

    protected synchronized void paintContent(Graphics g, int width, int height) {
        int room = width - 2 * Theme.MARGIN;
        g.setFont(Theme.BOLD);
        g.setColor(Theme.TEXT);
        int y = Text.paragraph(g, length, Theme.MARGIN, height / 4, room);
        g.setFont(Theme.MEDIUM);
        y = Text.paragraph(g, active ? "Playing. Centre stops." : "Centre plays.", Theme.MARGIN,
                y + Theme.SMALL.getHeight(), room);
        g.setFont(Theme.SMALL);
        g.setColor(Theme.MUTED);
        Text.paragraph(g, notice != null ? notice : format, Theme.MARGIN,
                y + Theme.SMALL.getHeight(), room);
    }

    protected void shown() {
        synchronized (this) {
            if (loading) {
                return;
            }
            loading = true;
        }
        new Thread() {
            public void run() {
                try {
                    Wav wav = Wav.parse(flow.app.outbox.media(item));
                    length = VoiceScreen.time(wav.millis());
                    format = wav.rate + " Hz" + (wav.channels > 1 ? ", stereo" : "");
                } catch (Throwable e) {
                    notice = "The recording could not be read";
                }
                flow.ui.repaint();
            }
        }.start();
    }

    protected void covered() {
        stop();
    }

    protected void left() {
        stop();
    }

    protected void select() {
        final int mine;
        synchronized (this) {
            if (active) {
                mine = -1;
            } else {
                active = true;
                notice = null;
                mine = ++run;
            }
        }
        if (mine < 0) {
            stop();
            return;
        }
        new Thread() {
            public void run() {
                Playback started = null;
                try {
                    started = flow.sound.play(Wav.expand(flow.app.outbox.media(item)),
                            new Runnable() {
                                public void run() {
                                    ended(mine);
                                }
                            });
                } catch (Throwable e) {
                    notice = "Cannot play: " + e.getMessage();
                    ended(mine);
                }
                synchronized (VoiceReviewScreen.this) {
                    if (mine == run) {
                        playback = started;
                        started = null;
                    }
                }
                // Stopped, or over, before it could be kept.
                if (started != null) {
                    started.stop();
                }
                flow.ui.repaint();
            }
        }.start();
    }

    private void ended(int which) {
        synchronized (this) {
            if (which != run) {
                return;
            }
        }
        stop();
        flow.ui.repaint();
    }

    private void stop() {
        Playback old;
        synchronized (this) {
            run++;
            active = false;
            old = playback;
            playback = null;
        }
        if (old != null) {
            old.stop();
        }
    }
}
