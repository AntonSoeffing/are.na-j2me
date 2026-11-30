package arena.app;

import arena.store.Account;
import arena.store.ChannelList;
import arena.store.Entropy;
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
    private static final String ABOUT = "About";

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
            ui().replace(this, new ChannelsScreen(app));
        } else if (item == STOP) {
            app.stopRefresh();
            ui().remove(this);
        } else if (item == SIZE) {
            app.nextPhotoSize();
        } else if (item == VOICE) {
            app.toggleVoiceQuality();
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

    private Vector items() {
        Vector items = new Vector();
        items.addElement(OUTBOX);
        if (app.account() != null) {
            items.addElement(app.isRefreshing() ? STOP : REFRESH);
        }
        items.addElement(SIZE);
        items.addElement(VOICE);
        items.addElement(IMPORT);
        if (app.account() != null) {
            items.addElement(FORGET);
        }
        items.addElement(ABOUT);
        return items;
    }

    private String label(String item) {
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
        return item;
    }

    private String about() {
        Account account = app.account();
        ChannelList channels = app.channels();
        Runtime runtime = Runtime.getRuntime();
        String who = account == null ? "not set up"
                : account.userName.length() == 0 ? "not checked yet" : account.userName;
        return "Are.na for the W910i\n\nAccount: " + who
                + "\nChannels stored: " + (channels == null ? 0 : channels.size())
                + "\nIn the outbox: " + app.outbox.all().length
                + "\nRandom keys: " + app.entropy.keyCount() + " of " + Entropy.KEYS_NEEDED
                + "\nMemory: " + runtime.freeMemory() / 1024 + " KB free of "
                + runtime.totalMemory() / 1024 + " KB";
    }
}
