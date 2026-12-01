package arena.app;

import arena.api.Channel;
import arena.api.Entry;
import arena.store.ChannelList;
import arena.store.ChannelPick;
import arena.store.Item;
import arena.store.Recents;
import arena.sync.Connections;
import arena.sync.Loader;
import arena.ui.Keys;
import arena.ui.Text;
import arena.ui.Theme;
import java.util.Vector;
import javax.microedition.lcdui.Graphics;

/**
 * Where one capture or several pictures go, or which channels an existing block
 * is in.
 *
 * For a capture, recently used channels come first and the ones of the last send
 * are already marked. For a block, the channels it is in come first, marked;
 * unmarking one takes the block out of it, and nothing happens until "Apply".
 * The row above one's own channels makes a new one.
 */
final class PickerScreen extends ChannelTabsScreen {
    private static final int BOX = 11;
    private static final String NEW = "+ New channel";

    /* What is to be sent, or null when a block's channels are being chosen. */
    private final Item[] items;
    private final Entry block;
    /* The channel the block was listed in, or 0. */
    private final long from;
    private final Runnable back;
    /* The channels the block is in, as the server tells. */
    private final Connections connections;
    /* Channel objects chosen from, that the stored list does not hold. */
    private final Vector extras = new Vector();

    private ChannelPick pick;
    /* What the pick was made from, to notice a change. */
    private ChannelList source;
    private int builtExtras;
    private boolean builtComplete;
    private long[] builtConnected = new long[0];

    PickerScreen(Flow flow, Item[] items, Runnable back) {
        super(flow, true);
        this.items = items;
        this.back = back;
        block = null;
        from = 0;
        connections = null;
    }

    /** @param from the channel the block was listed in, or 0 */
    PickerScreen(Flow flow, Entry block, long from) {
        super(flow, true);
        this.block = block;
        this.from = block.connection != 0 ? from : 0;
        items = null;
        back = null;
        connections = new Connections(app.tokens(), block.id);
    }

    public String title() {
        ChannelPick p = pick();
        if (block == null) {
            int marked = p.markedCount();
            return marked > 0 ? marked + " selected" : "Send to";
        }
        int added = p.added().length;
        int removed = p.removed().length;
        if (added == 0 && removed == 0) {
            return "Connect";
        }
        return (added > 0 ? "+" + added + " " : "")
                + (removed > 0 ? "-" + removed + " " : "") + "to apply";
    }

    protected String badge() {
        return typed().length() > 0 ? "search " + typed() : app.sendBadge();
    }

    protected String leftLabel() {
        ChannelPick p = pick();
        if (block == null ? p.markedCount() > 0 : isChanged()) {
            return block == null ? "Send" : "Apply";
        }
        return isMine() && source == null ? "Refresh" : null;
    }

    private boolean isChanged() {
        ChannelPick p = pick();
        return p.added().length > 0 || p.removed().length > 0;
    }

    String mineFooter() {
        ChannelPick p = pick();
        if (app.channels() == null || app.isRefreshing()) {
            return app.status();
        }
        if (block != null) {
            if (isChanged()) {
                return "C reverts the changes";
            }
            if (connections.failure() != null) {
                return "* retries. " + App.describe(connections.failure());
            }
            if (!connections.isComplete()) {
                return "Checking where it is...";
            }
            int in = builtConnected.length;
            return "In " + in + (in == 1 ? " channel" : " channels") + ". Right: search more";
        }
        // A title belongs to one new capture.
        String more = items[0].kind == Item.CONNECT ? ""
                : items.length > 1 ? "   " + items.length + " pictures" : "   * title";
        if (p.markedCount() > 0) {
            return "C unmarks all" + more;
        }
        int last = flow.lastChannels().length;
        return (last > 0 ? "# same as last (" + last + ")" : "keys search") + more;
    }

    String serverFooter() {
        return block != null && isChanged() ? "C reverts the changes"
                : "Channels you can add to";
    }

    protected String emptyText() {
        return app.isRefreshing() ? "Fetching your channels..." : "No channels yet.";
    }

    Vector mineRows() {
        ChannelPick p = pick();
        Vector rows = new Vector();
        if (app.channels() != null && app.account() != null) {
            rows.addElement(NEW);
        }
        for (int i = 0; i < p.size(); i++) {
            rows.addElement(p.get(i));
        }
        return rows;
    }

    void paintChannel(Graphics g, Channel c, int width, int height) {
        ChannelPick p = pick();
        int row = p.find(c.id);
        if (isMine() && row >= 0 && p.startsRest(row)) {
            g.setColor(Theme.MUTED);
            g.drawLine(0, 0, width, 0);
        }
        boolean marked = p.isMarkedId(c.id);
        boolean connected = p.isConnectedId(c.id);
        int top = (height - BOX) / 2;
        int left = Theme.MARGIN;
        if (connected && !marked) {
            // To be taken out: crossed, in red.
            g.setColor(Theme.PRIVATE);
            g.drawRect(left, top, BOX - 1, BOX - 1);
            g.drawLine(left + 2, top + 2, left + BOX - 3, top + BOX - 3);
            g.drawLine(left + 2, top + BOX - 3, left + BOX - 3, top + 2);
        } else {
            g.setColor(Theme.TEXT);
            g.drawRect(left, top, BOX - 1, BOX - 1);
            if (marked && block != null && !connected) {
                // To be added: a plus, in green.
                g.setColor(Theme.OPEN);
                g.fillRect(left + 2, top + BOX / 2 - 1, BOX - 4, 3);
                g.fillRect(left + BOX / 2 - 1, top + 2, 3, BOX - 4);
            } else if (marked) {
                g.fillRect(left + 2, top + 2, BOX - 4, BOX - 4);
            }
        }
        int x = 2 * Theme.MARGIN + BOX;
        g.setColor(ChannelsScreen.color(c));
        Text.draw(g, Text.fit(c.title, Theme.MEDIUM, width - x - Theme.MARGIN), x,
                (height - Theme.MEDIUM.getHeight()) / 2, Graphics.TOP | Graphics.LEFT);
    }

    void picked(Channel channel) {
        if (pick().find(channel.id) < 0 && !knows(channel.id)) {
            extras.addElement(channel);
        }
        if (!pick().toggleId(channel.id)) {
            notice = full();
        }
    }

    void action(String action) {
        flow.newChannel(this);
    }

    /** Marks and selects a channel that has just been made. */
    void added(long id) {
        showMine();
        ChannelPick p = pick();
        if (!p.isMarkedId(id) && !p.toggleId(id)) {
            notice = full();
        }
        Vector rows = rows();
        for (int i = 0; i < rows.size(); i++) {
            Object row = rows.elementAt(i);
            if (row instanceof Channel && ((Channel) row).id == id) {
                selected = i;
            }
        }
    }

    protected void shown() {
        app.refreshIfStale();
        super.shown();
    }

    Loader.Task other() {
        return connections == null ? null : connections.next();
    }

    void searched(String digits) {
        pick().search(isMine() ? digits : "");
    }

    void cleared() {
        if (block == null) {
            pick().clearMarks();
        } else {
            pick().revert();
        }
    }

    protected boolean key(int key) {
        ChannelPick p = pick();
        if (key == Keys.SOFT_LEFT) {
            notice = null;
            if (block != null && isChanged()) {
                apply(p.added(), p.removed());
            } else if (block == null && p.markedCount() > 0) {
                remember(p.markedIds());
                flow.send(items, p.markedIds());
            } else if (source == null) {
                app.refresh();
            }
        } else if (key == Keys.SOFT_RIGHT && back != null) {
            app.pages.cancel(this);
            ui().remove(this);
            back.run();
        } else if (key == '#') {
            notice = null;
            if (block == null) {
                if (!flow.sendAsLast(items)) {
                    notice = "Nothing sent before";
                }
            } else if (flow.connectAsLast(block)) {
                close();
            } else {
                notice = "Nothing sent before";
            }
        } else if (key == '*' && isMine() && connections != null
                && connections.failure() != null) {
            connections.retry();
            load();
        } else if (key == '*' && isMine() && items != null && items.length == 1
                && items[0].kind != Item.CONNECT) {
            flow.editTitle(items[0]);
        } else if (key != Keys.CAMERA) {
            return super.key(key);
        }
        return true;
    }

    /* Connects and disconnects, asking first if the block is to leave anywhere. */
    private void apply(final long[] added, final long[] removed) {
        final Runnable go = new Runnable() {
            public void run() {
                remember(added);
                if (flow.apply(block, from, added, removed)) {
                    close();
                }
            }
        };
        if (removed.length == 0) {
            go.run();
            return;
        }
        StringBuffer question = new StringBuffer("Take this block out of ");
        if (removed.length == 1) {
            ChannelList list = merged();
            Channel c = list == null ? null : list.find(removed[0]);
            question.append(c == null ? "one channel" : "\"" + c.title + "\"");
        } else {
            question.append(removed.length).append(" channels");
        }
        question.append('?');
        if (builtComplete && added.length == 0 && removed.length == builtConnected.length) {
            question.append(" It will then be in none of your channels.");
        }
        ui().push(new ConfirmScreen("Disconnect", question.toString(), "Apply", "Cancel", go));
    }

    private void close() {
        app.pages.cancel(this);
        ui().remove(this);
    }

    /* Channels chosen from the server's results join the stored list. */
    private void remember(long[] ids) {
        for (int i = 0; i < ids.length; i++) {
            for (int j = 0; j < extras.size(); j++) {
                Channel c = (Channel) extras.elementAt(j);
                if (c.id == ids[i]) {
                    app.keepFound(c);
                }
            }
        }
    }

    private boolean knows(long id) {
        for (int i = 0; i < extras.size(); i++) {
            if (((Channel) extras.elementAt(i)).id == id) {
                return true;
            }
        }
        return false;
    }

    /* The stored list and the channels beside it; null if there is neither. */
    private ChannelList merged() {
        ChannelList list = app.channels();
        if (extras.isEmpty()) {
            return list;
        }
        if (list == null) {
            list = new ChannelList(0, new Channel[0]);
        }
        for (int i = 0; i < extras.size(); i++) {
            list = list.including((Channel) extras.elementAt(i));
        }
        return list;
    }

    /*
     * The channels the block is known to be in: those the server has told of,
     * and the one it was listed in, if that is one of the user's own.
     */
    private long[] connected(ChannelList own, Channel[] told) {
        Vector ids = new Vector();
        for (int i = 0; i < told.length; i++) {
            ids.addElement(new Long(told[i].id));
        }
        Channel c = from == 0 || own == null ? null : own.find(from);
        if (c != null && !c.found && !ids.contains(new Long(from))) {
            ids.addElement(new Long(from));
        }
        long[] all = new long[ids.size()];
        for (int i = 0; i < all.length; i++) {
            all[i] = ((Long) ids.elementAt(i)).longValue();
        }
        return all;
    }

    private static String full() {
        return "No more than " + ChannelPick.MAX + " channels";
    }

    /* The choice so far, made again when there is more or newer to choose from. */
    private synchronized ChannelPick pick() {
        ChannelList list = app.channels();
        boolean complete = connections != null && connections.isComplete();
        if (pick != null && list == source && extras.size() == builtExtras
                && complete == builtComplete) {
            return pick;
        }
        Channel[] told = complete ? connections.channels() : new Channel[0];
        for (int i = 0; i < told.length; i++) {
            if ((list == null || list.find(told[i].id) == null) && !knows(told[i].id)) {
                extras.addElement(told[i]);
            }
        }
        long[] connected = block == null ? new long[0] : connected(list, told);
        Recents recents = app.recents();
        long[] marks;
        if (block != null) {
            // What was chosen stays, and what turns out to hold the block is marked.
            Vector wanted = new Vector();
            long[] before = pick == null ? new long[0] : pick.markedIds();
            for (int i = 0; i < before.length; i++) {
                wanted.addElement(new Long(before[i]));
            }
            for (int i = 0; i < connected.length; i++) {
                if (!contains(builtConnected, connected[i])) {
                    wanted.addElement(new Long(connected[i]));
                }
            }
            marks = new long[wanted.size()];
            for (int i = 0; i < marks.length; i++) {
                marks[i] = ((Long) wanted.elementAt(i)).longValue();
            }
        } else if (pick != null && source != null) {
            marks = pick.markedIds();
        } else {
            marks = items[0].channels.length > 0 ? items[0].channels : recents.last;
        }
        boolean first = source == null;
        // The channel under the cursor stays there, though the order may change.
        int top = app.channels() != null && app.account() != null ? 1 : 0;
        int row = selected - top;
        long under = pick != null && isMine() && row > 0 && row < pick.size()
                ? pick.get(row).id : 0;
        ChannelPick next = new ChannelPick(merged(), recents, marks, connected);
        next.search(isMine() ? typed() : "");
        if (under != 0 && next.find(under) >= 0) {
            selected = next.find(under) + top;
        }
        pick = next;
        source = list;
        builtExtras = extras.size();
        builtComplete = complete;
        builtConnected = connected;
        if (first && list != null && isMine()) {
            // The first channel, so that a new one is never made by accident.
            selected = next.size() > 0 ? top : 0;
        }
        return pick;
    }

    private static boolean contains(long[] ids, long id) {
        for (int i = 0; i < ids.length; i++) {
            if (ids[i] == id) {
                return true;
            }
        }
        return false;
    }
}
