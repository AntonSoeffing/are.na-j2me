package arena.ui;

import java.util.Vector;
import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Graphics;

/**
 * The one full-screen canvas. It shows the top of a stack of screens between a
 * title bar and the soft key labels. Screens may be changed from any thread.
 */
public final class Ui extends Canvas {
    /* The screen on top and so many under it keep their pictures. */
    private static final int KEEPING = 3;

    public interface KeyListener {
        /** Sees every key press, with the phone's own key code. */
        void rawKey(int code);
    }

    private final Vector screens = new Vector();
    private final KeyListener listener;
    /* What the camera key does on screens that do not use it. */
    private Runnable cameraAction;
    /* What went wrong in a screen, shown until the next key; or null. */
    private String failure;
    /* The screen last found on top, and whether the canvas is on display. */
    private Screen front;
    private boolean visible;

    public Ui(KeyListener listener) {
        this.listener = listener;
        setFullScreenMode(true);
    }

    /** An error in a screen that has not been read yet, or null. */
    public String failure() {
        return failure;
    }

    private void failed(Screen screen, Throwable e) {
        String where;
        try {
            where = screen.title();
        } catch (Throwable again) {
            where = screen.getClass().getName();
        }
        failure = "Error in " + where + ": " + e;
        System.out.println(failure);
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

    /** Has every screen but the one on top give up what it can, for want of memory. */
    public void shed() {
        shed(1);
    }

    private void shed(int keeping) {
        Screen[] under;
        synchronized (screens) {
            under = new Screen[Math.max(screens.size() - keeping, 0)];
            for (int i = 0; i < under.length; i++) {
                under[i] = (Screen) screens.elementAt(i);
            }
        }
        for (int i = 0; i < under.length; i++) {
            under[i].shed();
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

    /** Whether the canvas is what the phone shows, as last told. */
    public boolean isOnDisplay() {
        synchronized (screens) {
            return visible;
        }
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
        // Where what stands at the right begins.
        int taken = edge;
        if (badge != null) {
            g.setFont(Theme.SMALL);
            g.setColor(Theme.MUTED);
            g.drawString(badge, edge, (header - Theme.SMALL.getHeight()) / 2,
                    Graphics.TOP | Graphics.RIGHT);
            taken -= Theme.SMALL.stringWidth(badge) + Theme.MARGIN;
        }
        String alert = screen.alert();
        if (alert != null) {
            int wide = Theme.SMALL.stringWidth(alert) + 2 * Theme.MARGIN;
            g.setColor(Theme.PRIVATE);
            g.fillRoundRect(taken - wide, 3, wide, header - 7, 6, 6);
            g.setFont(Theme.SMALL);
            g.setColor(0xffffff);
            g.drawString(alert, taken - wide + Theme.MARGIN,
                    (header - Theme.SMALL.getHeight()) / 2, Graphics.TOP | Graphics.LEFT);
            taken -= wide + Theme.MARGIN;
        }
        int room = taken - Theme.MARGIN;
        g.setFont(Theme.BOLD);
        g.setColor(Theme.TEXT);
        Text.draw(g, Text.fit(screen.title(), Theme.BOLD, room), Theme.MARGIN, 4,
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
        int clipX = g.getClipX();
        int clipY = g.getClipY();
        int clipWidth = g.getClipWidth();
        int clipHeight = g.getClipHeight();
        // Narrowed, not set: only a part may be wanted.
        g.clipRect(0, header, width, content);
        g.translate(0, header);
        g.setFont(Theme.MEDIUM);
        g.setColor(Theme.TEXT);
        // Where it went back to, should the screen fail halfway through.
        int x = g.getTranslateX();
        int y = g.getTranslateY();
        try {
            screen.paint(g, width, content);
        } catch (Throwable e) {
            failed(screen, e);
        }
        g.translate(x - g.getTranslateX(), y - g.getTranslateY());
        g.translate(0, -header);
        g.setClip(clipX, clipY, clipWidth, clipHeight);
        if (failure != null) {
            g.setClip(0, header, width, content);
            g.setColor(Theme.BACKGROUND);
            g.fillRect(0, height - footer - 4 * Theme.SMALL.getHeight(), width,
                    4 * Theme.SMALL.getHeight());
            g.setFont(Theme.SMALL);
            g.setColor(Theme.PRIVATE);
            Text.paragraph(g, failure, Theme.MARGIN,
                    height - footer - 4 * Theme.SMALL.getHeight(), width - 2 * Theme.MARGIN);
            g.setClip(clipX, clipY, clipWidth, clipHeight);
        }
    }

    /** Has a part of the screen's content drawn again, which is quicker. */
    public void repaintContent(int x, int y, int width, int height) {
        repaint(x, contentTop() + y, width, height);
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
        failure = null;
        Screen screen = top();
        if (screen != null) {
            boolean used = false;
            try {
                used = screen.key(key);
                if (!used && key == Keys.CAMERA && cameraAction != null) {
                    cameraAction.run();
                }
            } catch (Throwable e) {
                failed(screen, e);
            }
            // Back works even from a screen that fails.
            if (!used && key == Keys.SOFT_RIGHT) {
                remove(screen);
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
        // Browsing can go deep, and each screen's pictures take memory.
        shed(KEEPING);
        repaint();
    }
}
