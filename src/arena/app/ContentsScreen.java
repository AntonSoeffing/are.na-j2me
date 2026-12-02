package arena.app;

import arena.api.Channel;
import arena.api.Entry;
import arena.api.PictureAddress;
import arena.media.FileNames;
import arena.sync.Feed;
import arena.sync.Loader;
import arena.sync.PictureTask;
import arena.ui.Keys;
import arena.ui.Screen;
import arena.ui.Text;
import arena.ui.Theme;
import java.util.Enumeration;
import java.util.Hashtable;
import java.util.Vector;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

/**
 * A channel's contents, or the blocks a search found, as a grid of one to three
 * columns, with small pictures for what is in view and a little beyond. A
 * channel has a second tab with what there is to know about it; the tabs are
 * above the first row.
 */
final class ContentsScreen extends Screen implements Loader.Source, PictureTask.Receiver {
    /* The width of the frame around the cell under the cursor. */
    private static final int FRAME = 3;
    private static final int PADDING = 3;
    private static final int SCROLL_BAR = 3;
    /* The room at each side of the grid; the scroll bar is in the right one. */
    private static final int SIDE_MARGIN = SCROLL_BAR + 1;
    private static final int MOST_GIVEN_UP = 8;
    /* Small views kept for 1, 2 and 3 columns: about two pages and some. */
    private static final int[] KEPT = {6, 14, 36};
    /* Of a text, this much is enough to fill a cell. */
    private static final int[] CELL_TEXT = {900, 360, 160};
    private static final String[] TABS = {"Blocks", "Info"};
    /* Stand for a picture that did not arrive, and one that cannot be shown. */
    private static final Object MISSED = new Object();
    private static final Object NONE = new Object();

    private final Flow flow;
    private final App app;
    private final Feed feed;
    private final String name;
    /* What there is to know about the channel; null for a search. */
    private final InfoPage info;
    /* What is fetched from the API for the tab shown. */
    private final Loader.Source pages = new Loader.Source() {
        public Loader.Task next() {
            return showsInfo() ? info.next() : feed.next();
        }
    };

    /* Whether the second tab is shown, and whether the cursor is on the tabs. */
    private boolean second;
    private boolean onTabs;

    private int columns;
    private int selected;
    /* The top row on screen, and how many rows fitted when last drawn. */
    private int first;
    private int rows = 1;
    /* The width and height a small view may have; 0 before the first drawing. */
    private int side;
    /* Answer to the last key, shown instead of the footer. */
    private String notice;
    /* Views by address, and the addresses in the order they were made. */
    private final Hashtable views = new Hashtable();
    private final Vector order = new Vector();
    /* The lines of the cells that show words, by entry. */
    private final Hashtable words = new Hashtable();

    ContentsScreen(Flow flow, Feed feed, String name) {
        this.flow = flow;
        app = flow.app;
        this.feed = feed;
        this.name = name;
        columns = app.gridColumns();
        info = feed.query() == null ? new InfoPage(app, feed.channel()) : null;
    }

    private boolean showsInfo() {
        return second;
    }

    public String title() {
        return name;
    }

    protected String badge() {
        String sending = app.sendBadge();
        if (sending != null) {
            return sending;
        }
        int size = feed.size();
        return second || size == 0 ? null
                : (selected + 1) + "/" + Math.max(feed.total(), size);
    }

    protected String leftLabel() {
        if (second) {
            return null;
        }
        if (feed.failure() != null) {
            return "Retry";
        }
        Entry entry = current();
        return !onTabs && entry != null && entry.kind != Entry.CHANNEL ? "Connect" : null;
    }

    protected void paint(Graphics g, int width, int height) {
        if (second) {
            int strip = Parts.tabsHeight() + 1;
            Parts.tabs(g, TABS, 1, onTabs, 0, width);
            int clipX = g.getClipX();
            int clipY = g.getClipY();
            int clipWidth = g.getClipWidth();
            int clipHeight = g.getClipHeight();
            g.translate(0, strip);
            g.clipRect(0, 0, width, height - strip);
            info.paint(g, width, height - strip, !onTabs);
            g.translate(0, -strip);
            g.setClip(clipX, clipY, clipWidth, clipHeight);
            load();
            return;
        }
        int size = feed.size();
        if (size == 0) {
            int top = 0;
            if (info != null) {
                Parts.tabs(g, TABS, 0, onTabs, 0, width);
                top = Parts.tabsHeight() + 1;
            }
            g.setFont(Theme.MEDIUM);
            g.setColor(Theme.MUTED);
            Throwable failure = feed.failure();
            String text = failure != null ? App.describe(failure)
                    : !feed.isComplete() ? "Loading..."
                    : feed.query() != null ? "Nothing found." : "This channel is empty.";
            Text.paragraph(g, text, Theme.MARGIN, top + Theme.MARGIN,
                    width - 2 * Theme.MARGIN);
            load();
            return;
        }
        height -= Theme.SMALL.getHeight() + 4;
        g.setColor(Theme.LINE);
        g.drawLine(0, height, width, height);
        g.setFont(Theme.SMALL);
        g.setColor(Theme.MUTED);
        selected = Math.min(selected, size - 1);
        Text.draw(g, Text.fit(footer(), Theme.SMALL, width - 2 * Theme.MARGIN), Theme.MARGIN,
                height + 3, Graphics.TOP | Graphics.LEFT);

        int strip = info != null ? Parts.tabsHeight() + 1 : 0;
        int cell = (width - 2 * SIDE_MARGIN) / columns;
        // Cells give up a little where that fits three rows below the tabs.
        int fitting = (height - strip) / 3;
        if (columns == 3 && fitting < cell && cell - fitting <= MOST_GIVEN_UP) {
            cell = fitting;
        }
        // The same room on both sides.
        if ((width - cell * columns) % 2 != 0) {
            cell--;
        }
        int left = (width - cell * columns) / 2;
        int total = (size + columns - 1) / columns;
        int above;
        synchronized (this) {
            // The tabs scroll away with the first row.
            int atTop = Math.max((height - strip) / cell, 1);
            int further = Math.max(height / cell, 1);
            side = cell - 2 * FRAME;
            int row = selected / columns;
            if (onTabs) {
                first = 0;
            } else if (row < first) {
                first = row;
            } else if (first == 0 && row >= atTop) {
                first = Math.max(row - further + 1, 1);
            } else if (first > 0 && row >= first + further) {
                first = row - further + 1;
            }
            first = Math.max(Math.min(first, Math.max(total - further, total > atTop ? 1 : 0)),
                    0);
            above = first == 0 ? strip : 0;
            rows = first == 0 ? atTop : further;
        }
        if (above > 0) {
            Parts.tabs(g, TABS, 0, onTabs, 0, width);
        }
        // Nothing may reach into the footer; the row cut off shows there is more.
        int clipX = g.getClipX();
        int clipY = g.getClipY();
        int clipWidth = g.getClipWidth();
        int clipHeight = g.getClipHeight();
        g.clipRect(0, above, width, height - above);
        int gridX = g.getClipX();
        int gridY = g.getClipY();
        int gridWidth = g.getClipWidth();
        int gridHeight = g.getClipHeight();
        for (int i = first * columns; i < size && i < (first + rows + 1) * columns; i++) {
            int x = left + (i % columns) * cell;
            int y = above + (i / columns - first) * cell;
            g.setClip(gridX, gridY, gridWidth, gridHeight);
            paintCell(g, feed.get(i), i == selected && !onTabs, x, y, cell);
        }
        g.setClip(clipX, clipY, clipWidth, clipHeight);
        if (total > rows) {
            int room = height - above;
            int bar = Math.max(room * rows / total, 8);
            int top = above + (room - bar) * first / Math.max(total - rows, 1);
            g.setColor(Theme.MUTED);
            g.fillRect(width - SCROLL_BAR, top, SCROLL_BAR, bar);
        }
        feed.reached(Math.min(size, (first + rows) * columns) - 1);
        load();
    }

    private void paintCell(Graphics g, Entry entry, boolean chosen, int x, int y, int cell) {
        if (chosen) {
            g.setColor(Theme.TEXT);
            g.fillRect(x, y, cell, cell);
        }
        int inner = cell - 2 * FRAME;
        int left = x + FRAME;
        int top = y + FRAME;
        g.setColor(Theme.BACKGROUND);
        g.fillRect(left, top, inner, inner);
        Object view = entry.picture.length() > 0 ? views.get(entry.picture) : NONE;
        if (view instanceof Image) {
            g.drawImage((Image) view, x + cell / 2, y + cell / 2,
                    Graphics.HCENTER | Graphics.VCENTER);
            return;
        }
        if (view == null) {
            // On its way.
            g.setColor(Theme.HIGHLIGHT);
            g.fillRect(left, top, inner, inner);
            return;
        }
        boolean channel = entry.kind == Entry.CHANNEL;
        g.setColor(channel ? ChannelsScreen.color(entry.channel) : Theme.LINE);
        g.drawRect(left, top, inner - 1, inner - 1);
        Font font = columns == 1 ? Theme.MEDIUM : Theme.SMALL;
        Vector lines = lines(entry, font, inner - 2 * PADDING);
        int line = font.getHeight();
        int fit = Math.max((inner - 2) / line, 1);
        int shown = Math.min(lines.size(), fit);
        // A channel's name stands in the middle, as on Are.na.
        int ty = channel ? top + (inner - shown * line) / 2 : top + 1;
        g.clipRect(left + 1, top + 1, inner - 2, inner - 2);
        g.setFont(font);
        g.setColor(channel ? ChannelsScreen.color(entry.channel) : Theme.TEXT);
        for (int i = 0; i < shown; i++) {
            String s = (String) lines.elementAt(i);
            if (channel) {
                Text.draw(g, s, x + cell / 2, ty + i * line, Graphics.TOP | Graphics.HCENTER);
            } else {
                Text.draw(g, s, left + PADDING, ty + i * line, Graphics.TOP | Graphics.LEFT);
            }
        }
    }

    /* The words that stand for an entry without a picture. */
    private Vector lines(Entry entry, Font font, int width) {
        Vector lines = (Vector) words.get(entry);
        if (lines == null) {
            String text;
            if (entry.kind == Entry.TEXT && entry.text.length() > 0) {
                text = entry.text;
            } else if (entry.kind == Entry.PENDING) {
                text = "Pending";
            } else {
                text = entry.label();
                if (entry.kind == Entry.ATTACHMENT) {
                    String type = extension(entry.filename);
                    text = type.length() > 0 ? type + "\n" + text : text;
                }
            }
            if (text.length() > CELL_TEXT[columns - 1]) {
                text = text.substring(0, CELL_TEXT[columns - 1]);
            }
            lines = Text.wrap(text, font, width);
            words.put(entry, lines);
        }
        return lines;
    }

    private String footer() {
        if (onTabs) {
            return "Left, right: Blocks or Info";
        }
        if (notice != null) {
            return notice;
        }
        Throwable failure = feed.failure();
        if (failure != null) {
            return App.describe(failure);
        }
        Entry entry = current();
        if (entry == null) {
            return "";
        }
        if (views.get(entry.picture) == MISSED) {
            return "No picture. * tries again";
        }
        String label = entry.kind == Entry.CHANNEL
                ? entry.channel.contents + " items  " + entry.label() : entry.label();
        if (feed.query() != null) {
            return (feed.isNewestFirst() ? "# best first   " : "# newest first   ") + label;
        }
        return feed.isStale() ? "Offline copy   " + label : label;
    }

    protected boolean key(int key) {
        notice = null;
        if (key == Keys.SOFT_RIGHT) {
            cancel();
            // Not used here, so that the screen is closed.
            return false;
        }
        if (info != null && (onTabs || second)) {
            if (key == Keys.LEFT || key == Keys.RIGHT) {
                second = !second;
                load();
                return true;
            }
        }
        if (onTabs) {
            if (key == Keys.DOWN) {
                onTabs = false;
            } else if (key != Keys.UP && key != Keys.SELECT) {
                return false;
            }
            return true;
        }
        if (second) {
            return infoKey(key);
        }
        if (key == '*') {
            retry();
            return true;
        }
        if (key == Keys.SOFT_LEFT && feed.failure() != null) {
            retry();
            return true;
        }
        if (key == '1') {
            zoom(columns + 1);
            return true;
        }
        if (key == '3') {
            zoom(columns - 1);
            return true;
        }
        if (key == '0') {
            // From the server again.
            cancel();
            feed.reload();
            selected = 0;
            first = 0;
            forgetViews();
            shown();
            return true;
        }
        if (key == '#' && feed.query() != null) {
            cancel();
            ui().replace(this, new ContentsScreen(flow, feed.resorted(), name));
            return true;
        }
        if (key == Keys.UP && info != null && selected < columns) {
            onTabs = true;
            return true;
        }
        int count = feed.size();
        if (count == 0) {
            return false;
        }
        // Going past an end leads to the other one only once the end is known.
        boolean around = feed.isComplete();
        int page = rows * columns;
        if (key == Keys.LEFT) {
            selected = selected > 0 ? selected - 1 : around ? count - 1 : 0;
        } else if (key == Keys.RIGHT) {
            selected = selected < count - 1 ? selected + 1 : around ? 0 : selected;
        } else if (key == Keys.UP) {
            if (selected >= columns) {
                selected -= columns;
            } else if (around) {
                // To the bottom of the same column.
                int bottom = (count - 1) / columns * columns + selected;
                selected = bottom < count ? bottom : Math.max(bottom - columns, 0);
            }
        } else if (key == Keys.DOWN) {
            if (selected + columns < count) {
                selected += columns;
            } else if (selected / columns < (count - 1) / columns) {
                selected = count - 1;
            } else if (around) {
                selected %= columns;
            }
        } else if (key == Keys.PAGE_UP) {
            selected = Math.max(selected - page, 0);
        } else if (key == Keys.PAGE_DOWN) {
            selected = Math.min(selected + page, count - 1);
        } else if (key == Keys.SELECT) {
            open(feed.get(selected));
        } else if (key == Keys.SOFT_LEFT) {
            Entry entry = feed.get(selected);
            if (entry.kind != Entry.CHANNEL) {
                flow.connect(entry, feed.channel());
            }
        } else {
            return false;
        }
        return true;
    }

    private boolean infoKey(int key) {
        if (key == Keys.UP) {
            if (!info.up()) {
                onTabs = true;
            }
        } else if (key == Keys.DOWN) {
            info.down();
        } else if (key == Keys.PAGE_UP) {
            info.page(-1);
        } else if (key == Keys.PAGE_DOWN) {
            info.page(1);
        } else if (key == '*' || key == '0') {
            info.retry();
        } else if (key == Keys.SELECT) {
            Channel channel = info.selected();
            if (channel != null) {
                flow.browse(channel);
            }
        } else {
            return false;
        }
        load();
        return true;
    }

    private void zoom(int to) {
        to = Math.max(Math.min(to, 3), 1);
        if (to == columns) {
            return;
        }
        app.setGridColumns(to);
        synchronized (this) {
            columns = to;
            // Until drawn again, no size is known.
            side = 0;
            first = selected / columns;
        }
        forgetViews();
    }

    protected void shed() {
        forgetViews();
    }

    /* Views are of one size, and have to be made again for another. */
    private synchronized void forgetViews() {
        views.clear();
        order.removeAllElements();
        words.clear();
    }

    private void open(Entry entry) {
        if (entry.kind == Entry.CHANNEL) {
            flow.browse(entry.channel);
        } else {
            ui().push(new EntryScreen(flow, feed, selected, this));
        }
    }

    /* Moves the cursor, when another entry has been looked at on its own. */
    void select(int index) {
        selected = index;
    }

    protected void shown() {
        app.pages.want(pages);
        app.pictures.want(this);
    }

    protected void left() {
        app.pages.release(pages);
        app.pictures.release(this);
    }

    private void cancel() {
        app.pages.cancel(pages);
        app.pictures.cancel(this);
    }

    private void load() {
        if (second ? info.needsMore() : feed.needsMore()) {
            app.pages.kick(pages);
        }
        if (next() != null) {
            app.pictures.kick(this);
        }
    }

    private void retry() {
        feed.retry();
        synchronized (this) {
            Vector failed = new Vector();
            for (Enumeration e = views.keys(); e.hasMoreElements();) {
                Object url = e.nextElement();
                if (views.get(url) == MISSED) {
                    failed.addElement(url);
                }
            }
            for (int i = 0; i < failed.size(); i++) {
                views.remove(failed.elementAt(i));
                order.removeElement(failed.elementAt(i));
            }
        }
        load();
    }

    /* The pictures on this page and the next that are not here yet. */
    public synchronized Loader.Task next() {
        if (side == 0 || second) {
            return null;
        }
        int end = Math.min(feed.size(), (first + 2 * rows) * columns);
        for (int i = first * columns; i < end; i++) {
            String url = feed.get(i).picture;
            if (url.length() > 0 && !views.containsKey(url)) {
                // Asked for at the size of a cell, which keeps it small.
                return new PictureTask(url, PictureAddress.still(url, side), app.cache, this);
            }
        }
        return null;
    }

    public void got(String url, byte[] file) {
        int room = side;
        if (room == 0) {
            return;
        }
        Object view = NONE;
        try {
            view = flow.decode(file, room, room);
        } catch (OutOfMemoryError e) {
            // Not the picture's fault, so it can be tried again.
            view = MISSED;
        } catch (Throwable e) {
            // Not a picture the phone can show; its name will do.
        }
        // Not if the grid has been zoomed in the meantime.
        if (room == side) {
            keep(url, view);
        }
    }

    public void missed(String url, Throwable why) {
        keep(url, MISSED);
    }

    private synchronized void keep(String url, Object view) {
        if (views.put(url, view) != null) {
            return;
        }
        order.addElement(url);
        if (order.size() <= KEPT[columns - 1]) {
            return;
        }
        // The oldest that is not wanted now makes room.
        int end = Math.min(feed.size(), (first + 2 * rows) * columns);
        for (int i = 0; i < order.size(); i++) {
            String old = (String) order.elementAt(i);
            boolean needed = false;
            for (int j = first * columns; j < end && !needed; j++) {
                needed = feed.get(j).picture.equals(old);
            }
            if (!needed) {
                views.remove(old);
                order.removeElementAt(i);
                return;
            }
        }
    }

    private Entry current() {
        return selected < feed.size() ? feed.get(selected) : null;
    }

    /* A file's type, as the end of its name says. */
    static String extension(String name) {
        String last = FileNames.last(name);
        int dot = last.lastIndexOf('.');
        return dot < 0 || last.length() - dot > 6 ? "" : last.substring(dot + 1).toUpperCase();
    }
}
