package arena.ui;

import java.util.Vector;
import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Graphics;

/**
 * The one full-screen canvas. It shows the top of a stack of screens between a
 * title bar and the soft key labels. Screens may be changed from any thread.
 */
public final class Ui extends Canvas {
    public interface KeyListener {
        /** Sees every key press, with the phone's own key code. */
        void rawKey(int code);
    }

    private final Vector screens = new Vector();
    private final KeyListener listener;
    /* What the camera key does on screens that do not use it. */
    private Runnable cameraAction;
    /* The screen last found on top, and whether the canvas is on display. */
    private Screen front;
    private boolean visible;

    public Ui(KeyListener listener) {
        this.listener = listener;
        setFullScreenMode(true);
    }

    public void setCameraAction(Runnable cameraAction) {
        this.cameraAction = cameraAction;
    }

    public void push(Screen screen) {
        synchronized (screens) {
            screen.ui = this;
            screens.addElement(screen);
        }
        changed();
    }

    /** Puts a screen in the place of another, or on top if that one has gone. */
    public void replace(Screen old, Screen screen) {
        synchronized (screens) {
            screen.ui = this;
            int at = screens.indexOf(old);
            if (at < 0) {
                screens.addElement(screen);
            } else {
                screens.setElementAt(screen, at);
            }
        }
        changed();
    }

    /** Takes a screen off the stack. The first screen stays. */
    public void remove(Screen screen) {
        synchronized (screens) {
            if (screens.indexOf(screen) > 0) {
                screens.removeElement(screen);
            }
        }
        changed();
    }

    public void popToRoot() {
        synchronized (screens) {
            while (screens.size() > 1) {
                screens.removeElementAt(screens.size() - 1);
            }
        }
        changed();
    }

    /** Tells the screen on top that the app is closing. */
    public void close() {
        Screen old;
        synchronized (screens) {
            old = front;
            front = null;
            visible = false;
        }
        if (old != null) {
            old.left();
        }
    }

    public Screen top() {
        synchronized (screens) {
            return screens.isEmpty() ? null : (Screen) screens.lastElement();
        }
    }

    /** Where on the display a screen's content starts. */
    public int contentTop() {
        return Theme.BOLD.getHeight() + 8;
    }

    /** The height a screen's content gets on this display. */
    public int contentHeight() {
        return getHeight() - contentTop() - (Theme.BOLD.getHeight() + 6);
    }

    protected void showNotify() {
        Screen screen;
        synchronized (screens) {
            visible = true;
            screen = front;
        }
        if (screen != null) {
            screen.shown();
        }
    }

    protected void hideNotify() {
        Screen screen;
        synchronized (screens) {
            visible = false;
            screen = front;
        }
        if (screen != null) {
            screen.covered();
        }
    }

    protected void paint(Graphics g) {
        render(g, getWidth(), getHeight());
    }

    /** Draws the whole display at the given size. */
    public void render(Graphics g, int width, int height) {
        g.setColor(Theme.BACKGROUND);
        g.fillRect(0, 0, width, height);
        Screen screen = top();
        if (screen == null) {
            return;
        }
        int header = contentTop();
        int footer = Theme.BOLD.getHeight() + 6;

        String badge = screen.badge();
        int edge = width - Theme.CORNER;
        int room = edge - Theme.MARGIN;
        if (badge != null) {
            g.setFont(Theme.SMALL);
            g.setColor(Theme.MUTED);
            g.drawString(badge, edge, (header - Theme.SMALL.getHeight()) / 2,
                    Graphics.TOP | Graphics.RIGHT);
            room -= Theme.SMALL.stringWidth(badge) + Theme.MARGIN;
        }
        g.setFont(Theme.BOLD);
        g.setColor(Theme.TEXT);
        g.drawString(Text.fit(screen.title(), Theme.BOLD, room), Theme.MARGIN, 4,
                Graphics.TOP | Graphics.LEFT);
        g.setColor(Theme.LINE);
        g.drawLine(0, header - 1, width, header - 1);
        g.drawLine(0, height - footer, width, height - footer);

        // The soft key labels, in the title's font.
        g.setColor(Theme.TEXT);
        String left = screen.leftLabel();
        if (left != null) {
            g.drawString(left, Theme.MARGIN, height - 3, Graphics.BOTTOM | Graphics.LEFT);
        }
        String right = screen.rightLabel();
        if (right != null) {
            g.drawString(right, width - Theme.MARGIN, height - 3,
                    Graphics.BOTTOM | Graphics.RIGHT);
        }

        int content = height - header - footer;
        g.setClip(0, header, width, content);
        g.translate(0, header);
        g.setFont(Theme.MEDIUM);
        g.setColor(Theme.TEXT);
        screen.paint(g, width, content);
        g.translate(0, -header);
        g.setClip(0, 0, width, height);
    }

    protected void keyPressed(int code) {
        handleKey(code);
    }

    /** What a key press does. */
    public void handleKey(int code) {
        listener.rawKey(code);
        dispatch(Keys.of(this, code));
    }

    protected void keyRepeated(int code) {
        int key = Keys.of(this, code);
        if (key == Keys.UP || key == Keys.DOWN || key == Keys.PAGE_UP
                || key == Keys.PAGE_DOWN) {
            dispatch(key);
        }
    }

    protected void keyReleased(int code) {
        handleRelease(code);
    }

    /** What letting a key go does. */
    public void handleRelease(int code) {
        Screen screen = top();
        if (screen != null) {
            screen.released(Keys.of(this, code));
        }
        repaint();
    }

    protected void sizeChanged(int width, int height) {
        repaint();
    }

    private void dispatch(int key) {
        Screen screen = top();
        if (screen != null && !screen.key(key)) {
            if (key == Keys.SOFT_RIGHT) {
                remove(screen);
            } else if (key == Keys.CAMERA && cameraAction != null) {
                cameraAction.run();
            }
        }
        repaint();
    }

    /* Lets the screens know when the one on top is another. */
    private void changed() {
        Screen old;
        Screen now;
        boolean show;
        synchronized (screens) {
            old = front;
            now = screens.isEmpty() ? null : (Screen) screens.lastElement();
            front = now;
            show = visible;
        }
        if (old != now) {
            if (old != null) {
                old.left();
            }
            if (show && now != null) {
                now.shown();
            }
        }
        repaint();
    }
}
