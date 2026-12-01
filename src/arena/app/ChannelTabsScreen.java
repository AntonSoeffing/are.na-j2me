package arena.app;

import arena.api.ArenaApi;
import arena.api.Channel;
import arena.store.Keypad;
import arena.sync.ChannelResults;
import arena.sync.Loader;
import arena.ui.Keys;
import arena.ui.ListScreen;
import arena.ui.Text;
import arena.ui.Theme;
import java.util.Vector;
import javax.microedition.lcdui.Graphics;

/**
 * A list of channels in three tabs, changed with left and right: the stored list
 * of one's own, those of the people and channels one follows, and all of
 * Are.na. The last two ask the server; without words, the followed tab lists
 * what changed lately. With the keypad open, digits narrow what a tab lists.
 */
abstract class ChannelTabsScreen extends ListScreen implements Loader.Source {
    private static final String[] TABS = {"Mine", "Network", "All"};
    /** The row that asks for words to search the server with. */
    static final String SEARCH = "Search channels...";

    final Flow flow;
    final App app;
    private final boolean addable;
    private int tab = ArenaApi.MINE;
    /* The words searched for, shared by the server's tabs. */
    private String query = "";
    private String typed = "";
    private final ChannelResults[] results = new ChannelResults[TABS.length];
    /* Answer to the last key, shown instead of the hint. */
    String notice;

    /** @param addable lists on the server's tabs only channels one may add to */
    ChannelTabsScreen(Flow flow, boolean addable) {
        this.flow = flow;
        app = flow.app;
        this.addable = addable;
    }

    /** The rows of one's own tab: actions as Strings, then Channel objects. */
    abstract Vector mineRows();

    /** The actions above the channels on the server's tabs. */
    Vector serverActions() {
        Vector actions = new Vector();
        actions.addElement(SEARCH);
        return actions;
    }

    /** The select key was pressed on a channel. */
    abstract void picked(Channel channel);

    /** The select key was pressed on an action other than SEARCH. */
    abstract void action(String action);

    abstract void paintChannel(Graphics g, Channel channel, int width, int height);

    /** Whether words have been searched for on the server. */
    final synchronized boolean hasQuery() {
        return query.length() > 0;
    }

    /** The hint below one's own tab, and below the server's tabs. */
    abstract String mineFooter();

    abstract String serverFooter();

    /** The digits that narrow one's own tab have changed. */
    void searched(String digits) {
    }

    /** C was pressed with no digits to delete. */
    void cleared() {
    }

    /** Something else this screen wants fetched, before any search; or null. */
    Loader.Task other() {
        return null;
    }

    /** The tab shown: ArenaApi.MINE, NETWORK or ALL. */
    final int tab() {
        return tab;
    }

    final boolean isMine() {
        return tab == ArenaApi.MINE;
    }

    final String typed() {
        return typed;
    }

    /** Back to one's own tab, with nothing typed. */
    final void showMine() {
        tab = ArenaApi.MINE;
        typed = "";
        searched("");
    }

    /** The rows of the tab shown. */
    final Vector rows() {
        if (tab == ArenaApi.MINE) {
            return mineRows();
        }
        Vector rows = serverActions();
        ChannelResults found = results();
        for (int i = 0; found != null && i < found.size(); i++) {
            Channel c = found.get(i);
            if (typed.length() == 0 || Keypad.matches(Keypad.keys(c.title), typed)) {
                rows.addElement(c);
            }
        }
        return rows;
    }

    /* The search of the tab shown, made when first needed; null if there is none. */
    private synchronized ChannelResults results() {
        if (tab == ArenaApi.MINE || (tab == ArenaApi.ALL && query.length() == 0)) {
            return null;
        }
        if (results[tab] == null) {
            results[tab] = new ChannelResults(app.tokens(), query, tab, addable);
        }
        return results[tab];
    }

    protected final int count() {
        return rows().size();
    }

    protected void paint(Graphics g, int width, int height) {
        int strip = Parts.tabsHeight() + 1;
        Parts.tabs(g, TABS, tab, false, 0, width);
        g.translate(0, strip);
        g.setFont(Theme.MEDIUM);
        super.paint(g, width, height - strip);
        g.translate(0, -strip);
        load();
    }

    protected final void paintRow(Graphics g, int index, int width, int height) {
        Vector rows = rows();
        if (index >= rows.size()) {
            return;
        }
        Object row = rows.elementAt(index);
        if (row instanceof Channel) {
            paintChannel(g, (Channel) row, width, height);
            return;
        }
        String label = (String) row;
        if (label == SEARCH && !isMine() && query.length() > 0) {
            label = "Search: " + query;
        }
        Text.draw(g, Text.fit(label, Theme.MEDIUM, width - 2 * Theme.MARGIN), Theme.MARGIN,
                (height - Theme.MEDIUM.getHeight()) / 2, Graphics.TOP | Graphics.LEFT);
    }

    protected final void chosen(int index) {
        Object row = rows().elementAt(index);
        if (row instanceof Channel) {
            picked((Channel) row);
        } else if (row == SEARCH) {
            flow.ask("Search channels", query, new Flow.Asked() {
                public void words(String words) {
                    search(words);
                }
            });
        } else {
            action((String) row);
        }
    }

    /* Searches the server for these words, on the tab shown. */
    private synchronized void search(String words) {
        query = words;
        typed = "";
        for (int i = 0; i < results.length; i++) {
            results[i] = null;
        }
        selectFirst();
    }

    protected final String footer() {
        if (notice != null) {
            return notice;
        }
        if (typed.length() > 0 && !app.isRefreshing()) {
            return hasChannel() ? "0 shows all, C deletes"
                    : isMine() ? "No match. Right: search more" : "No match. 0 shows all";
        }
        if (isMine()) {
            return mineFooter();
        }
        ChannelResults found = results();
        if (found == null) {
            return "Search all of Are.na by words";
        }
        if (found.failure() != null) {
            return "* retries. " + App.describe(found.failure());
        }
        if (found.size() == 0) {
            return found.isComplete() ? "No channels found" : "Searching...";
        }
        return query.length() > 0 ? "C clears the search" : serverFooter();
    }

    protected boolean key(int key) {
        notice = null;
        if (key == Keys.LEFT || key == Keys.RIGHT) {
            synchronized (this) {
                tab = (tab + (key == Keys.LEFT ? TABS.length - 1 : 1)) % TABS.length;
                typed = "";
            }
            searched("");
            selectFirst();
        } else if (key >= '1' && key <= '9') {
            narrow(typed + (char) key);
        } else if (key == '0') {
            narrow("");
        } else if (key == Keys.CLEAR) {
            if (typed.length() > 0) {
                narrow(typed.substring(0, typed.length() - 1));
            } else if (!isMine() && hasQuery()) {
                search("");
            } else {
                cleared();
            }
        } else if (key == '*' && results() != null && results().failure() != null) {
            results().retry();
        } else if (key == Keys.SOFT_RIGHT) {
            app.pages.cancel(this);
            // Not used here, so that the screen is closed.
            return false;
        } else {
            boolean used = super.key(key);
            ChannelResults found = results();
            if (found != null) {
                found.reached(selected - serverActions().size());
            }
            load();
            return used;
        }
        load();
        return true;
    }

    private void narrow(String digits) {
        typed = digits;
        searched(digits);
        selectFirst();
    }

    /* The first channel, or else the first row. */
    final void selectFirst() {
        Vector rows = rows();
        selected = 0;
        for (int i = 0; i < rows.size(); i++) {
            if (rows.elementAt(i) instanceof Channel) {
                selected = i;
                return;
            }
        }
    }

    private boolean hasChannel() {
        Vector rows = rows();
        return rows.size() > 0 && rows.lastElement() instanceof Channel;
    }

    protected void shown() {
        app.pages.want(this);
    }

    protected void left() {
        app.pages.release(this);
    }

    /** Has the loader look again for something to fetch. */
    final void load() {
        if (next() != null) {
            app.pages.kick(this);
        }
    }

    public final Loader.Task next() {
        Loader.Task task = other();
        if (task != null) {
            return task;
        }
        ChannelResults found = results();
        return found == null ? null : found.next();
    }
}
