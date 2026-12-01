package arena.ui;

import javax.microedition.lcdui.Graphics;

/**
 * A screen of rows with one selected. Up and down move by a row, left, right
 * and the volume keys by a page.
 */
public abstract class ListScreen extends Screen {
    private static final int SCROLL_BAR = 3;

    protected int selected;
    private int first;
    /* Rows that fitted when last drawn. */
    private int visible = 1;

    protected abstract int count();

    /** Draws one row. The origin is its top left corner, the font is set. */
    protected abstract void paintRow(Graphics g, int index, int width, int height);

    /** The select key was pressed on a row. */
    protected void chosen(int index) {
    }

    /** A line kept below the rows, or null. */
    protected String footer() {
        return null;
    }

    /** Shown instead of the rows when there are none. */
    protected String emptyText() {
        return "Nothing here";
    }

    protected void paint(Graphics g, int width, int height) {
        String footer = footer();
        if (footer != null) {
            int line = Theme.SMALL.getHeight() + 4;
            height -= line;
            g.setColor(Theme.LINE);
            g.drawLine(0, height, width, height);
            g.setFont(Theme.SMALL);
            g.setColor(Theme.MUTED);
            Text.draw(g, Text.fit(footer, Theme.SMALL, width - 2 * Theme.MARGIN), Theme.MARGIN,
                    height + 3, Graphics.TOP | Graphics.LEFT);
        }
        int count = count();
        if (count == 0) {
            g.setFont(Theme.MEDIUM);
            g.setColor(Theme.MUTED);
            Text.paragraph(g, emptyText(), Theme.MARGIN, Theme.MARGIN,
                    width - 2 * Theme.MARGIN);
            return;
        }
        int row = Theme.MEDIUM.getHeight() + 8;
        visible = Math.max(height / row, 1);
        selected = Math.max(Math.min(selected, count - 1), 0);
        if (selected < first) {
            first = selected;
        } else if (selected >= first + visible) {
            first = selected - visible + 1;
        }
        first = Math.max(Math.min(first, count - visible), 0);

        int rowWidth = count > visible ? width - SCROLL_BAR : width;
        for (int i = first; i < count && i < first + visible; i++) {
            int y = (i - first) * row;
            if (i == selected) {
                g.setColor(Theme.HIGHLIGHT);
                // Edge to edge; the scroll bar goes on top.
                g.fillRect(0, y, width, row);
            }
            g.translate(0, y);
            g.setFont(Theme.MEDIUM);
            g.setColor(Theme.TEXT);
            paintRow(g, i, rowWidth, row);
            g.translate(0, -y);
        }
        if (count > visible) {
            int whole = visible * row;
            int size = Math.max(whole * visible / count, 8);
            int top = (whole - size) * first / (count - visible);
            g.setColor(Theme.MUTED);
            g.fillRect(rowWidth, top, SCROLL_BAR, size);
        }
    }

    protected boolean key(int key) {
        int count = count();
        if (count == 0) {
            return false;
        }
        // The list may have shrunk since it was drawn.
        selected = Math.max(Math.min(selected, count - 1), 0);
        if (key == Keys.UP) {
            selected = (selected + count - 1) % count;
        } else if (key == Keys.DOWN) {
            selected = (selected + 1) % count;
        } else if (key == Keys.PAGE_UP || key == Keys.LEFT) {
            selected = Math.max(selected - visible, 0);
        } else if (key == Keys.PAGE_DOWN || key == Keys.RIGHT) {
            selected = Math.min(selected + visible, count - 1);
        } else if (key == Keys.SELECT) {
            chosen(selected);
        } else {
            return false;
        }
        return true;
    }
}
