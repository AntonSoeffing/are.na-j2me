package arena.app;

import arena.ui.ListScreen;
import arena.ui.Theme;
import java.util.Vector;
import javax.microedition.lcdui.Graphics;

/** Everything that is not on a key of its own. */
public final class MenuScreen extends ListScreen {
    private static final String OUTBOX = "Outbox";
    private static final String REFRESH = "Refresh channels";
    private static final String STOP = "Stop refreshing";
    private static final String SIZE = "Photo size";
    private static final String VOICE = "Voice quality";
    private static final String IMPORT = "Import token";
    private static final String FORGET = "Remove token";
    private static final String THEME = "Theme";
    private static final String LIMIT = "Cache limit";
    private static final String CLEAR = "Clear cache";
    private static final String ABOUT = "About";
    private static final String UPDATE = "Check for update";

    private final Flow flow;
    private final App app;

    public MenuScreen(Flow flow) {
        this.flow = flow;
        app = flow.app;
    }

    public String title() {
        return "Menu";
    }

    protected int count() {
        return items().size();
    }

    protected void paintRow(Graphics g, int index, int width, int height) {
        Vector items = items();
        if (index < items.size()) {
            g.drawString(label((String) items.elementAt(index)), Theme.MARGIN,
                    (height - Theme.MEDIUM.getHeight()) / 2, Graphics.TOP | Graphics.LEFT);
        }
    }

    protected void chosen(int index) {
        String item = (String) items().elementAt(index);
        if (item == OUTBOX) {
            ui().replace(this, new OutboxScreen(flow));
        } else if (item == REFRESH) {
            app.refresh();
            ui().replace(this, new ChannelsScreen(flow));
        } else if (item == STOP) {
            app.stopRefresh();
            ui().remove(this);
        } else if (item == SIZE) {
            app.nextPhotoSize();
        } else if (item == VOICE) {
            app.toggleVoiceQuality();
        } else if (item == THEME) {
            app.toggleTheme();
        } else if (item == LIMIT) {
            app.nextCacheLimit();
        } else if (item == CLEAR) {
            app.cache.clear();
        } else if (item == UPDATE) {
            ui().replace(this, new UpdateScreen(app, null));
        } else if (item == IMPORT) {
            ui().replace(this, new SetupScreen(app));
        } else if (item == FORGET) {
            ui().replace(this, new ConfirmScreen("Remove token",
                    "Remove the token and the channel list from this app?",
                    "Remove", "Cancel", new Runnable() {
                        public void run() {
                            app.forget();
                        }
                    }));
        } else {
            ui().replace(this, new AboutScreen(app));
        }
    }

    private Vector items() {
        Vector items = new Vector();
        // At the top when there is something to install, else further down.
        boolean ready = app.updates.ready() != null;
        if (ready) {
            items.addElement(UPDATE);
        }
        items.addElement(OUTBOX);
        if (app.account() != null) {
            items.addElement(app.isRefreshing() ? STOP : REFRESH);
        }
        items.addElement(SIZE);
        items.addElement(VOICE);
        items.addElement(THEME);
        items.addElement(LIMIT);
        items.addElement(CLEAR);
        items.addElement(IMPORT);
        if (app.account() != null) {
            items.addElement(FORGET);
        }
        if (!ready && app.updates.isOn()) {
            items.addElement(UPDATE);
        }
        items.addElement(ABOUT);
        return items;
    }

    private String label(String item) {
        if (item == UPDATE) {
            String ready = app.updates.ready();
            return ready == null ? UPDATE : "Update to " + ready;
        }
        if (item == OUTBOX) {
            int n = app.outbox.all().length;
            return n > 0 ? OUTBOX + " (" + n + ")" : OUTBOX;
        }
        if (item == SIZE) {
            return SIZE + ": " + app.photoWidth() + "x" + app.photoHeight();
        }
        if (item == VOICE) {
            return VOICE + (app.isFullVoice() ? ": 16 bit" : ": normal");
        }
        if (item == THEME) {
            return THEME + (Theme.isDark() ? ": dark" : ": light");
        }
        if (item == LIMIT) {
            int kb = app.cacheLimit();
            return LIMIT + ": " + (kb == 0 ? "off" : kb < 1024 ? kb + " KB" : kb / 1024 + " MB");
        }
        if (item == CLEAR) {
            return CLEAR + " (" + (app.cache.stored() + 1023) / 1024 + " KB)";
        }
        return item;
    }
}
