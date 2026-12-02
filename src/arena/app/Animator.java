package arena.app;

import arena.media.Gif;
import java.util.Vector;
import javax.microedition.lcdui.Image;

/**
 * Plays one animated picture on a thread of its own and has it drawn again. The
 * phone decodes slowly, so a large picture plays slower than it should rather
 * than skipping. A short one is decoded only once: its frames are kept.
 *
 * To spare the battery it stands still while it cannot be seen, and once nothing
 * has been done for a while.
 */
final class Animator {
    /* Time left to the rest of the app between two frames. */
    private static final int BREATH = 10;
    /* The bytes the kept frames of one picture may take. */
    private static final int KEPT = 2 * 1024 * 1024;

    private final Runnable repaint;
    /* The picture playing, or null, and the thread that plays it. */
    private Clip clip;
    private Thread thread;
    /* How long it plays on without a touch(), and until when that is. */
    private final int idle;
    private long until;
    private boolean hidden;

    Animator(Runnable repaint, int idle) {
        this.repaint = repaint;
        this.idle = idle;
    }

    /** It is being looked at: plays on for a while from now. */
    synchronized void touch() {
        hidden = false;
        until = System.currentTimeMillis() + idle;
        notifyAll();
    }

    /** It cannot be seen: stands still until touch(). */
    synchronized void rest() {
        hidden = true;
    }

    /**
     * Takes the file of a picture as far as it is here, and plays it at a size
     * that fits. Another picture before it stops.
     */
    synchronized void feed(String url, byte[] file, int length, boolean finished, int width,
            int height) {
        if (clip == null || !clip.url.equals(url)) {
            clip = new Clip(url, new Gif(width, height));
            thread = null;
            until = System.currentTimeMillis() + idle;
        }
        clip.file = file;
        clip.length = length;
        clip.finished = finished;
        clip.news = true;
        clip.waiting = false;
        if (thread == null) {
            thread = new Thread() {
                public void run() {
                    play(this);
                }
            };
            thread.start();
        }
        notifyAll();
    }

    /** The frame to show now, or null if there is none yet. */
    synchronized Image frame(String url) {
        return clip != null && clip.url.equals(url) ? clip.frame : null;
    }

    /** Whether all of the file has been tried and nothing in it can be shown. */
    synchronized boolean isBroken(String url) {
        return clip != null && clip.url.equals(url) && clip.finished && clip.waiting
                && clip.frame == null;
    }

    /** Drops the picture and ends the thread. */
    synchronized void stop() {
        clip = null;
        thread = null;
        notifyAll();
    }

    private void play(Thread self) {
        while (true) {
            Clip current;
            byte[] file = null;
            int length = 0;
            boolean finished = false;
            synchronized (this) {
                if (thread != self) {
                    return;
                }
                current = clip;
                // With a first frame to show, it may stand still.
                boolean still = current.waiting || (current.frame != null
                        && (hidden || System.currentTimeMillis() >= until));
                long left = still ? 0 : current.due - System.currentTimeMillis();
                if (still || left > 0) {
                    try {
                        wait(left);
                    } catch (InterruptedException e) {
                        return;
                    }
                    continue;
                }
                if (current.news) {
                    file = current.file;
                    length = current.length;
                    finished = current.finished;
                    current.news = false;
                }
            }
            long start = System.currentTimeMillis();
            Image frame = null;
            int delay = 0;
            if (current.replaying) {
                frame = (Image) current.kept.elementAt(current.at);
                delay = ((Integer) current.delays.elementAt(current.at)).intValue();
                current.at = (current.at + 1) % current.kept.size();
            } else {
                // The decoder is used by this thread only.
                if (file != null) {
                    current.gif.source(file, length, finished);
                }
                try {
                    if (current.gif.next()) {
                        frame = Image.createRGBImage(current.gif.pixels(), current.gif.width(),
                                current.gif.height(), false);
                        delay = current.gif.delay();
                        current.keep(frame, delay);
                    }
                } catch (OutOfMemoryError e) {
                    // Without the kept frames there may be room again.
                    current.kept = null;
                    frame = null;
                } catch (RuntimeException e) {
                    // A broken file; its last good frame stays.
                    frame = null;
                }
            }
            synchronized (this) {
                if (frame != null) {
                    current.frame = frame;
                    current.due = start + delay;
                } else if (!current.news) {
                    // Until more of the file arrives, or for good.
                    current.waiting = true;
                }
            }
            if (frame != null || finished) {
                repaint.run();
            }
            try {
                Thread.sleep(BREATH);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private static final class Clip {
        final String url;
        final Gif gif;
        byte[] file;
        int length;
        boolean finished;
        /* The file has more to it than the decoder has been told. */
        boolean news;
        /* There is no further frame for now. */
        boolean waiting;
        Image frame;
        long due;
        /* The frames from the first on and their times, while there is room. */
        Vector kept = new Vector();
        Vector delays = new Vector();
        /* All frames are kept: the next to show. */
        boolean replaying;
        int at;

        Clip(String url, Gif gif) {
            this.url = url;
            this.gif = gif;
        }

        /* Keeps a frame just decoded, or sees that all of them are there. */
        void keep(Image image, int delay) {
            if (kept == null) {
                return;
            }
            if (gif.frame() == 1 && kept.size() > 1) {
                // Round again: this was the first, so the second comes next.
                replaying = true;
                at = 1;
            } else if (gif.frame() == kept.size() + 1
                    && (kept.size() + 1) * 4 * gif.width() * gif.height() <= KEPT) {
                kept.addElement(image);
                delays.addElement(new Integer(delay));
            } else {
                kept = null;
            }
        }
    }
}
