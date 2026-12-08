package arena.probe;

import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.CommandListener;
import javax.microedition.lcdui.Display;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Form;
import javax.microedition.lcdui.Graphics;
import javax.microedition.media.Manager;
import javax.microedition.media.Player;
import javax.microedition.media.control.VideoControl;
import javax.microedition.midlet.MIDlet;

/**
 * Looks for a way to reach the inner camera: tries one camera address after
 * another and shows each one's viewfinder. A or centre goes on, B goes back,
 * 0 takes a picture (only its size is kept), C shows everything found.
 */
public class CameraProbe extends MIDlet implements CommandListener {
    private static final String[] LOCATORS = {
        "capture://video",
        "capture://devcam0",
        "capture://devcam1",
        "capture://devcam2",
        "capture://image",
        "capture://video?camera=front",
        "capture://video?camera=secondary",
        "capture://video?camera=2",
        "capture://video?devcam=1",
        "capture://video?width=176&height=144",
    };
    private static final int TOP = 84;

    private final Command back = new Command("Back", Command.BACK, 1);
    private final Command exit = new Command("Exit", Command.EXIT, 2);
    private final String[] results = new String[LOCATORS.length];
    private final String[] shots = new String[LOCATORS.length];
    private String controls = "";
    private View view;
    private int index;
    private boolean busy;
    private Player player;
    private VideoControl video;

    protected void startApp() {
        if (view == null) {
            view = new View();
            Display.getDisplay(this).setCurrent(view);
            show(0);
        }
    }

    protected void pauseApp() {
    }

    protected void destroyApp(boolean unconditional) {
        close();
    }

    public void commandAction(Command c, Displayable d) {
        if (c == exit) {
            close();
            notifyDestroyed();
        } else {
            Display.getDisplay(this).setCurrent(view);
            show(index);
        }
    }

    /* Opening can wait on a permission question, so not on the key thread. */
    private void show(final int next) {
        synchronized (this) {
            if (busy) {
                return;
            }
            busy = true;
            index = next;
        }
        results[next] = null;
        view.repaint();
        new Thread() {
            public void run() {
                close();
                results[next] = open(LOCATORS[next]);
                System.out.println(LOCATORS[next] + " -> " + results[next]);
                done();
            }
        }.start();
    }

    private String open(String locator) {
        try {
            player = Manager.createPlayer(locator);
            player.realize();
            if (locator.equals(LOCATORS[0])) {
                // A control of the maker's own for switching would show up here.
                StringBuffer s = new StringBuffer();
                javax.microedition.media.Control[] all = player.getControls();
                for (int i = 0; i < all.length; i++) {
                    s.append(all[i].getClass().getName()).append('\n');
                }
                controls = s.toString();
            }
            video = (VideoControl) player.getControl("VideoControl");
            if (video == null) {
                return "no viewfinder";
            }
            video.initDisplayMode(VideoControl.USE_DIRECT_VIDEO, view);
            int sw = video.getSourceWidth();
            int sh = video.getSourceHeight();
            int w = view.getWidth();
            int h = view.getHeight() - TOP;
            if (sw > 0 && sh > 0) {
                if (w * sh <= h * sw) {
                    h = w * sh / sw;
                } else {
                    w = h * sw / sh;
                }
            }
            video.setDisplaySize(w, h);
            video.setDisplayLocation((view.getWidth() - w) / 2, TOP);
            video.setVisible(true);
            player.start();
            return "OK, source " + sw + "x" + sh;
        } catch (Throwable e) {
            close();
            return e.toString();
        }
    }

    private void shoot() {
        synchronized (this) {
            if (busy || video == null) {
                return;
            }
            busy = true;
        }
        shots[index] = "taking...";
        view.repaint();
        final int at = index;
        new Thread() {
            public void run() {
                try {
                    byte[] jpeg = video.getSnapshot("encoding=jpeg");
                    shots[at] = "picture " + size(jpeg) + ", " + jpeg.length + " B";
                } catch (Throwable e) {
                    shots[at] = "picture: " + e;
                }
                System.out.println(shots[at]);
                done();
            }
        }.start();
    }

    private synchronized void done() {
        busy = false;
        view.repaint();
    }

    private void close() {
        if (video != null) {
            try {
                video.setVisible(false);
            } catch (Exception ignored) {
            }
            video = null;
        }
        if (player != null) {
            player.close();
            player = null;
        }
    }

    private void report() {
        synchronized (this) {
            if (busy) {
                return;
            }
        }
        close();
        Form form = new Form("Camera probe");
        for (int i = 0; i < LOCATORS.length; i++) {
            if (results[i] != null) {
                form.append((i + 1) + " " + LOCATORS[i] + ": " + results[i]
                        + (shots[i] == null ? "" : "; " + shots[i]) + "\n");
            }
        }
        form.append("video.encodings: " + System.getProperty("video.encodings") + "\n");
        form.append("controls:\n" + controls);
        form.addCommand(back);
        form.addCommand(exit);
        form.setCommandListener(this);
        Display.getDisplay(this).setCurrent(form);
    }

    /* Width x height from a JPEG's frame header. */
    private static String size(byte[] b) {
        int i = 2;
        while (i + 8 < b.length && (b[i] & 0xff) == 0xff) {
            int marker = b[i + 1] & 0xff;
            if (marker >= 0xc0 && marker <= 0xc3) {
                return (((b[i + 7] & 0xff) << 8) | (b[i + 8] & 0xff)) + "x"
                        + (((b[i + 5] & 0xff) << 8) | (b[i + 6] & 0xff));
            }
            i += 2 + (((b[i + 2] & 0xff) << 8) | (b[i + 3] & 0xff));
        }
        return "of unknown size";
    }

    private final class View extends Canvas {
        private int last;

        View() {
            setFullScreenMode(true);
        }

        protected void keyPressed(int code) {
            last = code;
            int count = LOCATORS.length;
            if (code == -13 || code == -5 || code == -4) {
                show((index + 1) % count);
            } else if (code == -14 || code == -3) {
                show((index + count - 1) % count);
            } else if (code == KEY_NUM0) {
                shoot();
            } else if (code == -8) {
                report();
            }
            repaint();
        }

        protected void paint(Graphics g) {
            g.setColor(0x000000);
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setColor(0xffffff);
            g.setFont(Font.getFont(Font.FACE_SYSTEM, Font.STYLE_PLAIN, Font.SIZE_SMALL));
            int y = line(g, (index + 1) + "/" + LOCATORS.length + "  key " + last, 0);
            y = line(g, LOCATORS[index], y);
            String result = results[index];
            y = line(g, result == null ? "opening..." : result, y);
            if (shots[index] != null) {
                y = line(g, shots[index], y);
            }
            line(g, "A next  B back  0 shoot  C list", y);
        }

        /* Draws text, cut into as many lines as it needs, within the top part. */
        private int line(Graphics g, String s, int y) {
            Font f = g.getFont();
            int from = 0;
            while (from < s.length() && y + f.getHeight() <= TOP) {
                int to = s.length();
                while (to > from + 1 && f.substringWidth(s, from, to - from) > getWidth() - 4) {
                    to--;
                }
                g.drawSubstring(s, from, to - from, 2, y, Graphics.TOP | Graphics.LEFT);
                y += f.getHeight();
                from = to;
            }
            return y;
        }
    }
}
