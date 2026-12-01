package arena.app;

import arena.store.Item;
import arena.ui.Keys;
import arena.ui.Screen;
import arena.ui.Text;
import arena.ui.Theme;
import javax.microedition.lcdui.Graphics;

/** A look at, or a listen to, a capture before it goes anywhere. */
abstract class ReviewScreen extends Screen {
    /** Just captured, so going back means capturing it again. */
    static final int CAPTURED = 0;
    /** Opened from the outbox. */
    static final int STORED = 1;

    protected final Flow flow;
    protected final Item item;
    private final int origin;

    ReviewScreen(Flow flow, Item item, int origin) {
        this.flow = flow;
        this.item = item;
        this.origin = origin;
    }

    /** Draws what there is to see of the capture. */
    protected abstract void paintContent(Graphics g, int width, int height);

    /** The label for capturing again. */
    protected abstract String againLabel();

    /** Replaces this screen and its capture with a new try. */
    protected abstract void again();

    /** The centre key. */
    protected void select() {
        choose();
    }

    protected String badge() {
        return item.size / 1024 + " KB";
    }

    protected String leftLabel() {
        return settled() ? "Channels" : null;
    }

    protected String rightLabel() {
        return origin == CAPTURED ? againLabel() : "Back";
    }

    /** How much of the content area is left above the lines at the bottom. */
    static int room(int height) {
        return height - 2 * Theme.SMALL.getHeight() - 6;
    }

    protected void paint(Graphics g, int width, int height) {
        int line = Theme.SMALL.getHeight();
        g.setFont(Theme.SMALL);
        paintContent(g, width, room(height));
        g.setFont(Theme.SMALL);
        if (settled()) {
            int last = flow.lastChannels().length;
            String keys = (last > 0 ? "# same as last (" + last + ")   " : "") + "* title";
            g.setColor(Theme.MUTED);
            g.drawString(keys, Theme.MARGIN, height - line, Graphics.TOP | Graphics.LEFT);
        }
        if (item.title.length() > 0) {
            g.setColor(Theme.TEXT);
            Text.draw(g, Text.fit(item.title, Theme.SMALL, width - 2 * Theme.MARGIN),
                    Theme.MARGIN, height - 2 * line - 2, Graphics.TOP | Graphics.LEFT);
        }
    }

    protected boolean key(int key) {
        if (key == Keys.SOFT_LEFT) {
            choose();
        } else if (key == Keys.SELECT) {
            select();
        } else if (key == '#') {
            if (settled()) {
                flow.sendAsLast(new Item[] {item});
            }
        } else if (key == '*') {
            if (settled()) {
                flow.editTitle(item);
            }
        } else if (origin == CAPTURED && (key == Keys.SOFT_RIGHT || key == Keys.CLEAR)) {
            // Once on its way it is left alone, and only the screen goes.
            if (settled()) {
                again();
            } else {
                ui().remove(this);
            }
        } else if (key != Keys.CAMERA) {
            // The side button is easily pressed by accident; it does nothing here.
            return false;
        }
        return true;
    }

    private void choose() {
        if (settled()) {
            flow.choose(item, null);
        }
    }

    /* Still ours to change: not gone, going or possibly arrived. */
    private boolean settled() {
        return !item.removed && !item.maybeSent && flow.app.uploader.sending() != item;
    }
}
