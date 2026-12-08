package arena.ui;

import javax.microedition.lcdui.Graphics;

/** One screen: a title, two soft key labels and the area between. */
public abstract class Screen {
    /* Set when the screen is shown. */
    Ui ui;

    protected final Ui ui() {
        return ui;
    }

    public abstract String title();

    /** The screen is now the one on display. May be called again without a change. */
    protected void shown() {
    }

    /** Something outside the app is over it, such as a call or a question. */
    protected void covered() {
    }

    /** The screen has been closed or another one put on top of it. */
    protected void left() {
    }

    /**
     * Gives up what can be made again, such as decoded pictures. Called on
     * screens far enough under the one on top, and on any thread.
     */
    protected void shed() {
    }

    /** Short text at the right of the title bar, or null. */
    protected String badge() {
        return null;
    }

    /** A word to stand out in red beside the badge, or null. */
    protected String alert() {
        return null;
    }

    /** Label of the left soft key, or null. */
    protected String leftLabel() {
        return null;
    }

    /** Label of the right soft key, which goes back unless key() uses it. */
    protected String rightLabel() {
        return "Back";
    }

    /** Draws the content. The origin is its top left corner. */
    protected abstract void paint(Graphics g, int width, int height);

    /**
     * @param key one of Keys, or a keypad character
     * @return whether the key was used
     */
    protected boolean key(int key) {
        return false;
    }

    /** A key was let go; the same keys as for key(). */
    protected void released(int key) {
    }
}
