package arena.app;

import arena.store.Account;
import arena.store.ChannelList;
import arena.store.Entropy;
import arena.ui.ListScreen;
import arena.ui.Theme;
import javax.microedition.lcdui.Graphics;

/** Everything that is not on a key of its own. */
public final class MenuScreen extends ListScreen {
    private static final String REFRESH = "Refresh channels";
    private static final String STOP = "Stop refreshing";
    private static final String IMPORT = "Import token";
    private static final String FORGET = "Remove token";
    private static final String ABOUT = "About";

    private final App app;

    public MenuScreen(App app) {
        this.app = app;
    }

    public String title() {
        return "Menu";
    }

    protected int count() {
        return items().length;
    }

    protected void paintRow(Graphics g, int index, int width, int height) {
        String[] items = items();
        if (index < items.length) {
            g.drawString(items[index], Theme.MARGIN,
                    (height - Theme.MEDIUM.getHeight()) / 2, Graphics.TOP | Graphics.LEFT);
        }
    }

    protected void chosen(int index) {
        String item = items()[index];
        if (item == REFRESH) {
            app.refresh();
            ui().replace(this, new ChannelsScreen(app));
        } else if (item == STOP) {
            app.stopRefresh();
            ui().remove(this);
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
            ui().replace(this, new MessageScreen("About", about()));
        }
    }

    private String[] items() {
        if (app.account() == null) {
            return new String[] {IMPORT, ABOUT};
        }
        return new String[] {app.isRefreshing() ? STOP : REFRESH, IMPORT, FORGET, ABOUT};
    }

    private String about() {
        Account account = app.account();
        ChannelList channels = app.channels();
        Runtime runtime = Runtime.getRuntime();
        String who = account == null ? "not set up"
                : account.userName.length() == 0 ? "not checked yet" : account.userName;
        return "Are.na for the W910i\n\nAccount: " + who
                + "\nChannels stored: " + (channels == null ? 0 : channels.size())
                + "\nRandom keys: " + app.entropy.keyCount() + " of " + Entropy.KEYS_NEEDED
                + "\nMemory: " + runtime.freeMemory() / 1024 + " KB free of "
                + runtime.totalMemory() / 1024 + " KB";
    }
}
