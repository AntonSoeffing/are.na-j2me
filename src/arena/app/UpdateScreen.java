package arena.app;

import arena.sync.Updates;
import arena.ui.Keys;
import arena.ui.Screen;
import arena.ui.Text;
import arena.ui.Theme;
import arena.ui.Ui;
import javax.microedition.lcdui.Graphics;

/**
 * Offers to install a newer version. Opened from the menu it looks for one and
 * follows the check as it goes. Brought up by itself over the home screen, it is
 * no hindrance: any key but the two answers closes it and does what it does
 * there. Leaving it without installing keeps the question away for a while.
 */
final class UpdateScreen extends Screen {
    /* A question that appears by itself ignores "Install now" this long. */
    private static final int GUARD = 1000;

    private final App app;
    /* The screen it came up over by itself, or null if the user opened it. */
    private final HomeScreen home;
    private final long opened = System.currentTimeMillis();

    UpdateScreen(App app, HomeScreen home) {
        this.app = app;
        this.home = home;
        if (home == null) {
            app.updates.check(opened);
        }
    }

    public String title() {
        return "Update";
    }

    protected String leftLabel() {
        return app.updates.ready() == null ? null : "Install now";
    }

    protected String rightLabel() {
        return app.updates.ready() == null ? "Back" : "Later";
    }

    protected void paint(Graphics g, int width, int height) {
        g.setFont(Theme.SMALL);
        Text.paragraph(g, text(), Theme.MARGIN, Theme.MARGIN, width - 2 * Theme.MARGIN);
    }

    private String text() {
        Updates updates = app.updates;
        String ready = updates.ready();
        if (ready != null) {
            String note = updates.note();
            int size = updates.size();
            return "Version " + ready + " is ready. This is " + updates.installed() + "."
                    + (note.length() == 0 ? "" : "\n\n" + note)
                    + (size == 0 ? "" : "\n\nDownload: " + (size + 1023) / 1024 + " KB")
                    + "\n\nThe app closes, then the phone downloads and asks to install. Keep"
                    + " the data if it asks."
                    + (app.sendBadge() == null ? "" : " What is in the outbox is sent after.")
                    + (home == null ? "" : "\n\nAfter Later it asks again in "
                            + Updates.SILENCE / Updates.EVERY
                            + " days. The menu has it meanwhile.");
        }
        if (updates.isChecking()) {
            return "Looking for a newer version..";
        }
        String status = updates.status();
        return status.equals("ok") ? "Version " + updates.installed() + " is the latest."
                : "Could not check.\n\n" + status;
    }

    protected void left() {
        if (app.updates.ready() != null) {
            app.updates.asked(System.currentTimeMillis());
        }
    }

    protected boolean key(int key) {
        if (key == Keys.SOFT_LEFT) {
            // A press meant for the menu may arrive just as the question does.
            if (app.updates.ready() != null
                    && (home == null || System.currentTimeMillis() - opened >= GUARD)) {
                install();
            }
            return true;
        }
        if (home == null || key == Keys.SOFT_RIGHT) {
            return false;
        }
        ui().remove(this);
        home.press(key);
        return true;
    }

    private void install() {
        final Ui canvas = ui();
        canvas.remove(this);
        // Not on the key thread: the phone may take its time.
        new Thread() {
            public void run() {
                if (!app.install()) {
                    canvas.push(new MessageScreen("Not installed",
                            "The phone would not start\nthe installation."));
                }
            }
        }.start();
    }
}
