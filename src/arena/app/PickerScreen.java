package arena.app;

import arena.api.Channel;
import arena.store.ChannelList;
import arena.store.ChannelPick;
import arena.store.Item;
import arena.store.Recents;
import arena.ui.Keys;
import arena.ui.ListScreen;
import arena.ui.Text;
import arena.ui.Theme;
import javax.microedition.lcdui.Graphics;

/**
 * Where one capture, or several pictures, go. Recently used channels come first, the ones of the last
 * send already marked. With the keypad open, digits search the titles. The row
 * above the channels makes a new one.
 */
final class PickerScreen extends ListScreen {
    private static final int BOX = 11;

    private final Flow flow;
    private final Item[] items;
    private final Runnable back;
    private ChannelPick pick;
    /* The list the pick was made from, to notice a new one. */
    private ChannelList source;
    /* Answer to the last key, shown instead of the hint. */
    private String notice;

    PickerScreen(Flow flow, Item[] items, Runnable back) {
        this.flow = flow;
        this.items = items;
        this.back = back;
    }

    public String title() {
        int marked = pick().markedCount();
        return marked > 0 ? marked + " selected" : "Send to";
    }

    protected String badge() {
        String typed = pick().typed();
        return typed.length() > 0 ? "search " + typed : flow.app.sendBadge();
    }

    protected String leftLabel() {
        if (pick().markedCount() > 0) {
            return "Send";
        }
        return source == null ? "Refresh" : null;
    }

    protected String footer() {
        if (notice != null) {
            return notice;
        }
        ChannelPick p = pick();
        if (source == null || flow.app.isRefreshing()) {
            return flow.app.status();
        }
        if (p.typed().length() > 0) {
            return p.size() > 0 ? "0 shows all, C deletes" : "No match. 0 shows all";
        }
        // A title belongs to one capture.
        String more = items.length > 1 ? items.length + " pictures" : "* title";
        if (p.markedCount() > 0) {
            return "C unmarks all   " + more;
        }
        int last = flow.lastChannels().length;
        return (last > 0 ? "# same as last (" + last + ")   " : "keys search   ") + more;
    }

    protected String emptyText() {
        return flow.app.isRefreshing() ? "Fetching your channels..."
                : "No channels yet. The capture is kept in the outbox.";
    }

    protected int count() {
        ChannelPick p = pick();
        return extra() + p.size();
    }

    protected void paintRow(Graphics g, int index, int width, int height) {
        ChannelPick p = pick();
        int row = index - extra();
        if (row < 0) {
            g.drawString("+ New channel", Theme.MARGIN,
                    (height - Theme.MEDIUM.getHeight()) / 2, Graphics.TOP | Graphics.LEFT);
            return;
        }
        if (row >= p.size()) {
            return;
        }
        Channel c = p.get(row);
        if (p.startsRest(row)) {
            g.setColor(Theme.MUTED);
            g.drawLine(0, 0, width, 0);
        }
        int top = (height - BOX) / 2;
        g.setColor(Theme.TEXT);
        g.drawRect(Theme.MARGIN, top, BOX - 1, BOX - 1);
        if (p.isMarked(row)) {
            g.fillRect(Theme.MARGIN + 2, top + 2, BOX - 4, BOX - 4);
        }
        int x = 2 * Theme.MARGIN + BOX;
        g.setColor(c.visibility == Channel.OPEN ? Theme.OPEN
                : c.visibility == Channel.PRIVATE ? Theme.PRIVATE : Theme.TEXT);
        g.drawString(Text.fit(c.title, Theme.MEDIUM, width - x - Theme.MARGIN), x,
                (height - Theme.MEDIUM.getHeight()) / 2, Graphics.TOP | Graphics.LEFT);
    }

    protected void chosen(int index) {
        int row = index - extra();
        if (row < 0) {
            flow.newChannel(this);
        } else if (!pick().toggle(row)) {
            notice = full();
        }
    }

    /** Marks and selects a channel that has just been made. */
    void added(long id) {
        ChannelPick p = pick();
        p.search("");
        int row = p.find(id);
        if (row >= 0) {
            if (!p.isMarked(row) && !p.toggle(row)) {
                notice = full();
            }
            selected = row + extra();
        }
    }

    protected void shown() {
        flow.app.refreshIfStale();
    }

    protected boolean key(int key) {
        notice = null;
        ChannelPick p = pick();
        String typed = p.typed();
        if (key == Keys.SOFT_LEFT) {
            if (p.markedCount() > 0) {
                flow.send(items, p.markedIds());
            } else if (source == null) {
                flow.app.refresh();
            }
        } else if (key == Keys.SOFT_RIGHT && back != null) {
            ui().remove(this);
            back.run();
        } else if (key >= '1' && key <= '9') {
            search(typed + (char) key);
        } else if (key == '0') {
            search("");
        } else if (key == Keys.CLEAR) {
            if (typed.length() > 0) {
                search(typed.substring(0, typed.length() - 1));
            } else {
                p.clearMarks();
            }
        } else if (key == '#') {
            if (!flow.sendAsLast(items)) {
                notice = "Nothing sent before";
            }
        } else if (key == '*') {
            if (items.length == 1) {
                flow.editTitle(items[0]);
            }
        } else if (key != Keys.CAMERA) {
            return super.key(key);
        }
        return true;
    }

    private void search(String typed) {
        pick().search(typed);
        selectFirst();
    }

    /* The first channel, so that a new one is never made by accident. */
    private void selectFirst() {
        selected = pick.size() > 0 ? extra() : 0;
    }

    /* Rows above the channels: the one for a new channel, once there is a list. */
    private int extra() {
        pick();
        return source != null && flow.app.account() != null ? 1 : 0;
    }

    private static String full() {
        return "No more than " + ChannelPick.MAX + " channels";
    }

    /* The choice so far, made again when another channel list has arrived. */
    private synchronized ChannelPick pick() {
        ChannelList list = flow.app.channels();
        if (pick == null || list != source) {
            Recents recents = flow.app.recents();
            ChannelPick next = new ChannelPick(list, recents, pick != null && source != null
                    ? pick.markedIds()
                    : items[0].channels.length > 0 ? items[0].channels : recents.last);
            if (pick != null) {
                next.search(pick.typed());
            }
            boolean first = source == null;
            pick = next;
            source = list;
            if (first && list != null) {
                selectFirst();
            }
        }
        return pick;
    }
}
