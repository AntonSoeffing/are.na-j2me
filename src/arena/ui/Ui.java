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

    public Ui(KeyListener listener) {
        this.listener = listener;
        setFullScreenMode(true);
    }

    public void push(Screen screen) {
        synchronized (screens) {
            screen.ui = this;
            screens.addElement(screen);
        }
        repaint();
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
        repaint();
    }

    /** Takes a screen off the stack. The first screen stays. */
    public void remove(Screen screen) {
        synchronized (screens) {
            if (screens.indexOf(screen) > 0) {
                screens.removeElement(screen);
            }
        }
        repaint();
    }

    public void popToRoot() {
        synchronized (screens) {
            while (screens.size() > 1) {
                screens.removeElementAt(screens.size() - 1);
            }
        }
        repaint();
    }

    public Screen top() {
        synchronized (screens) {
            return screens.isEmpty() ? null : (Screen) screens.lastElement();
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
        int header = Theme.BOLD.getHeight() + 8;
        int footer = Theme.BOLD.getHeight() + 6;

        String badge = screen.badge();
        int room = width - 2 * Theme.MARGIN;
        if (badge != null) {
            g.setFont(Theme.SMALL);
            g.setColor(Theme.MUTED);
            g.drawString(badge, width - Theme.MARGIN, (header - Theme.SMALL.getHeight()) / 2,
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

    protected void sizeChanged(int width, int height) {
        repaint();
    }

    private void dispatch(int key) {
        Screen screen = top();
        if (screen != null && !screen.key(key) && key == Keys.SOFT_RIGHT) {
            remove(screen);
        }
        repaint();
    }
}
