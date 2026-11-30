package arena.app;

import arena.api.Channel;
import arena.store.ChannelList;
import arena.ui.Keys;
import arena.ui.ListScreen;
import arena.ui.Text;
import arena.ui.Theme;
import javax.microedition.lcdui.Graphics;

/** The cached channels, recently changed first. */
public final class ChannelsScreen extends ListScreen {
    private final App app;
    /* The list on screen, to keep the selection when a new one arrives. */
    private ChannelList shown;

    public ChannelsScreen(App app) {
        this.app = app;
    }

    public String title() {
        return "Channels";
    }

    protected String badge() {
        ChannelList list = app.channels();
        return list == null ? null : String.valueOf(list.size());
    }

    protected String leftLabel() {
        return app.isRefreshing() ? "Stop" : "Refresh";
    }

    protected String footer() {
        return app.status();
    }

    protected String emptyText() {
        return app.isRefreshing() ? "Fetching your channels..." : "No channels to show.";
    }

    protected int count() {
        ChannelList list = latest();
        return list == null ? 0 : list.size();
    }

    protected void paintRow(Graphics g, int index, int width, int height) {
        if (index >= shown.size()) {
            return;
        }
        Channel c = shown.get(index);
        String number = String.valueOf(c.contents);
        int y = (height - Theme.MEDIUM.getHeight()) / 2;
        g.setColor(color(c));
        g.drawString(Text.fit(c.title, Theme.MEDIUM,
                width - Theme.SMALL.stringWidth(number) - 3 * Theme.MARGIN),
                Theme.MARGIN, y, Graphics.TOP | Graphics.LEFT);
        g.setFont(Theme.SMALL);
        g.setColor(Theme.MUTED);
        g.drawString(number, width - Theme.MARGIN, (height - Theme.SMALL.getHeight()) / 2,
                Graphics.TOP | Graphics.RIGHT);
    }

    protected void chosen(int index) {
        Channel c = shown.get(index);
        String kind = c.visibility == Channel.OPEN ? "Open"
                : c.visibility == Channel.CLOSED ? "Closed" : "Private";
        ui().push(new MessageScreen(c.title, c.title + "\n\n" + kind + " channel, "
                + c.contents + " items.\n\nOpening channels is not in this version yet."));
    }

    protected boolean key(int key) {
        if (key == Keys.SOFT_LEFT) {
            if (app.isRefreshing()) {
                app.stopRefresh();
            } else {
                app.refresh();
            }
            return true;
        }
        return super.key(key);
    }

    private ChannelList latest() {
        ChannelList list = app.channels();
        if (list != shown) {
            if (list != null && shown != null && selected < shown.size()) {
                long id = shown.get(selected).id;
                for (int i = 0; i < list.size(); i++) {
                    if (list.get(i).id == id) {
                        selected = i;
                        break;
                    }
                }
            }
            shown = list;
        }
        return list;
    }

    private static int color(Channel c) {
        if (c.visibility == Channel.OPEN) {
            return Theme.OPEN;
        }
        return c.visibility == Channel.PRIVATE ? Theme.PRIVATE : Theme.TEXT;
    }
}
