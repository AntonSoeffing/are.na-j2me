package arena.app;

import arena.store.Account;
import arena.ui.Keys;
import arena.ui.Screen;
import arena.ui.Text;
import arena.ui.Theme;
import javax.microedition.lcdui.Graphics;

/**
 * The first screen: one direction of the navigation key per thing to do, so
 * that it works with the slider closed.
 */
public final class HomeScreen extends Screen {
    private static final int TILE_WIDTH = 74;
    private static final int TILE_HEIGHT = 56;
    private static final int GAP = 3;

    private final App app;
    private final Runnable exit;
    /* Answer to the last key, shown instead of the status. */
    private String notice;

    public HomeScreen(App app, Runnable exit) {
        this.app = app;
        this.exit = exit;
    }

    public String title() {
        return "Are.na";
    }

    protected String badge() {
        return app.isRefreshing() ? "syncing" : null;
    }

    protected String leftLabel() {
        return "Menu";
    }

    protected String rightLabel() {
        return "Exit";
    }

    protected void paint(Graphics g, int width, int height) {
        int x = width / 2 - TILE_WIDTH / 2;
        int y = 14 + TILE_HEIGHT + GAP;
        tile(g, x, y - TILE_HEIGHT - GAP, "Note", false);
        tile(g, x - TILE_WIDTH - GAP, y, "Gallery", false);
        tile(g, x, y, "Camera", false);
        tile(g, x + TILE_WIDTH + GAP, y, "Voice", false);
        tile(g, x, y + TILE_HEIGHT + GAP, "Channels", true);

        Account account = app.account();
        String status = notice;
        if (status == null) {
            status = account == null
                    ? "Not set up. Press the centre key to start." : app.status();
        }
        g.setFont(Theme.SMALL);
        g.setColor(Theme.MUTED);
        int top = y + 2 * TILE_HEIGHT + GAP + 14;
        Text.paragraph(g, status, Theme.MARGIN, top, width - 2 * Theme.MARGIN);
    }

    protected boolean key(int key) {
        notice = null;
        if (key == Keys.SOFT_LEFT) {
            ui().push(new MenuScreen(app));
        } else if (key == Keys.SOFT_RIGHT) {
            exit.run();
        } else if (app.account() == null && (key == Keys.SELECT || key == Keys.DOWN)) {
            ui().push(new SetupScreen(app));
        } else if (key == Keys.DOWN) {
            ui().push(new ChannelsScreen(app));
        } else if (key == Keys.UP || key == Keys.LEFT || key == Keys.RIGHT
                || key == Keys.SELECT || key == Keys.CAMERA) {
            notice = "Capture is not in this version yet.";
        } else {
            return false;
        }
        return true;
    }

    private static void tile(Graphics g, int x, int y, String label, boolean ready) {
        g.setColor(ready ? Theme.TEXT : Theme.LINE);
        g.drawRect(x, y, TILE_WIDTH - 1, TILE_HEIGHT - 1);
        g.setFont(Theme.MEDIUM);
        g.setColor(ready ? Theme.TEXT : Theme.MUTED);
        g.drawString(label, x + TILE_WIDTH / 2,
                y + (TILE_HEIGHT - Theme.MEDIUM.getHeight()) / 2,
                Graphics.TOP | Graphics.HCENTER);
    }
}
