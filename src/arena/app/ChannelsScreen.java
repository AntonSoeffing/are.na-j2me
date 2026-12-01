package arena.app;

import arena.api.ArenaApi;
import arena.api.Channel;
import arena.store.ChannelList;
import arena.store.Keypad;
import arena.ui.Keys;
import arena.ui.Theme;
import java.util.Vector;
import javax.microedition.lcdui.Graphics;

/**
 * Channels to look into: one's own, recently changed first, and those found on
 * the server. Each tab can search the blocks of its part of Are.na too.
 */
public final class ChannelsScreen extends ChannelTabsScreen {
    private static final String BLOCKS = "Search blocks...";

    /* The list and the digits the channels were picked from. */
    private ChannelList source;
    private String applied = "";
    /* Channel objects of the stored list that match. */
    private Vector matching = new Vector();

    public ChannelsScreen(Flow flow) {
        super(flow, false);
    }

    public String title() {
        return "Channels";
    }

    protected String badge() {
        if (typed().length() > 0) {
            return "search " + typed();
        }
        String sending = app.sendBadge();
        ChannelList list = app.channels();
        return sending != null ? sending
                : isMine() && list != null ? String.valueOf(list.size()) : null;
    }

    protected String leftLabel() {
        return !isMine() ? null : app.isRefreshing() ? "Stop" : "Refresh";
    }

    String mineFooter() {
        return app.status();
    }

    String serverFooter() {
        return "Left, right: where to search";
    }

    protected String emptyText() {
        return app.isRefreshing() ? "Fetching your channels..." : "No channels to show.";
    }

    Vector mineRows() {
        update();
        Vector rows = new Vector();
        if (app.account() != null) {
            rows.addElement(BLOCKS);
        }
        for (int i = 0; i < matching.size(); i++) {
            rows.addElement(matching.elementAt(i));
        }
        return rows;
    }

    Vector serverActions() {
        Vector actions = super.serverActions();
        actions.addElement(BLOCKS);
        return actions;
    }

    void paintChannel(Graphics g, Channel c, int width, int height) {
        Parts.channel(g, c, 0, width, height);
    }

    void picked(Channel channel) {
        flow.browse(channel);
    }

    void action(String action) {
        flow.searchBlocks(tab());
    }

    protected boolean key(int key) {
        update();
        if (key == Keys.SOFT_LEFT && isMine()) {
            notice = null;
            if (app.isRefreshing()) {
                app.stopRefresh();
            } else {
                app.refresh();
            }
            return true;
        }
        return super.key(key);
    }

    protected void shown() {
        app.refreshIfStale();
        super.shown();
    }

    void searched(String digits) {
        update();
    }

    /* Picks the channels again if the list or the digits have changed. */
    private synchronized void update() {
        ChannelList list = app.channels();
        String digits = isMine() ? typed() : "";
        if (list == source && digits.equals(applied)) {
            return;
        }
        // To stay on the same channel when a new list arrives.
        int extra = app.account() != null ? 1 : 0;
        int row = selected - extra;
        Channel kept = isMine() && list != source && row >= 0 && row < matching.size()
                ? (Channel) matching.elementAt(row) : null;
        boolean first = source == null;
        source = list;
        applied = digits;
        Vector found = new Vector();
        for (int i = 0; list != null && i < list.size(); i++) {
            Channel c = list.get(i);
            if (digits.length() == 0 || Keypad.matches(Keypad.keys(c.title), digits)) {
                found.addElement(c);
                if (kept != null && c.id == kept.id) {
                    selected = extra + found.size() - 1;
                }
            }
        }
        matching = found;
        if (first && list != null && isMine()) {
            // The first channel, which is what is most often wanted.
            selected = extra;
        }
    }

    static int color(Channel c) {
        if (c.visibility == Channel.OPEN) {
            return Theme.OPEN;
        }
        return c.visibility == Channel.PRIVATE ? Theme.PRIVATE : Theme.TEXT;
    }
}
