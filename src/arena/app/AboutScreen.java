package arena.app;

import arena.net.NoConnectionException;
import arena.store.Account;
import arena.store.ChannelList;
import arena.store.Entropy;
import arena.sync.Updates;
import arena.ui.Keys;
import arena.ui.Screen;
import arena.ui.Text;
import arena.ui.Theme;
import javax.microedition.lcdui.Graphics;

/** What the app is and how it is doing, the room left included. */
final class AboutScreen extends Screen {
    private final App app;
    /* The room free in the phone's memory and for records, once measured. */
    private volatile long[] room;
    private boolean measuring;
    private int scroll;
    private int length;

    AboutScreen(App app) {
        this.app = app;
    }

    public String title() {
        return "About";
    }

    protected void paint(Graphics g, int width, int height) {
        g.setFont(Theme.SMALL);
        int bottom = Text.paragraph(g, text(), Theme.MARGIN, Theme.MARGIN - scroll,
                width - 2 * Theme.MARGIN);
        length = bottom + scroll + Theme.MARGIN - height;
    }

    protected boolean key(int key) {
        int step = 2 * Theme.SMALL.getHeight();
        if (key == Keys.UP) {
            scroll = Math.max(scroll - step, 0);
        } else if (key == Keys.DOWN) {
            scroll = Math.max(Math.min(scroll + step, length), 0);
        } else {
            return false;
        }
        return true;
    }

    protected void shown() {
        synchronized (this) {
            if (measuring) {
                return;
            }
            measuring = true;
        }
        // On a thread: the phone may ask for permission.
        new Thread() {
            public void run() {
                room = app.freeRoom();
                ui().repaint();
            }
        }.start();
    }

    private String text() {
        Account account = app.account();
        ChannelList channels = app.channels();
        Runtime runtime = Runtime.getRuntime();
        String who = account == null ? "not set up"
                : account.userName.length() == 0 ? "not checked yet" : account.userName;
        long[] free = room;
        String unreached = NoConnectionException.latest();
        return "Are.na for the W910i " + app.updates.installed() + "\n\nAccount: " + who
                + "\nChannels stored: " + (channels == null ? 0 : channels.size())
                + "\nIn the outbox: " + app.outbox.all().length
                + "\nRandom keys: " + app.entropy.keyCount() + " of " + Entropy.KEYS_NEEDED
                + "\n\nFree on the phone: " + (free == null ? "..." : kilobytes(free[0]))
                + "\nFree for records: " + (free == null ? "..." : kilobytes(free[1]))
                + "\nCached: " + kilobytes(app.cache.stored())
                + "\nMemory: " + runtime.freeMemory() / 1024 + " KB free of "
                + runtime.totalMemory() / 1024 + " KB"
                + (unreached == null ? "" : "\n\nLast failed connection: " + unreached)
                + updates()
                + "\n\nEmoji: Twemoji, CC-BY 4.0";
    }

    /* Where updates come from and how the checks went; not the whole address. */
    private String updates() {
        Updates updates = app.updates;
        if (!updates.isOn()) {
            return "";
        }
        long at = updates.checkedAt();
        String status = updates.status();
        return "\n\nUpdates from " + updates.host()
                + (at == 0 ? "\nNot checked yet"
                        : "\nChecked " + App.age(System.currentTimeMillis() - at)
                        + "\nPublished: " + updates.published())
                + (status.length() == 0 || status.equals("ok") ? ""
                        : "\nLast check failed: " + status);
    }

    private static String kilobytes(long bytes) {
        if (bytes < 0) {
            return "unknown";
        }
        return bytes < 100L * 1024 * 1024 ? (bytes + 1023) / 1024 + " KB"
                : bytes / (1024 * 1024) + " MB";
    }
}
