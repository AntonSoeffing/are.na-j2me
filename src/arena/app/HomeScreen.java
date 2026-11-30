package arena.app;

import arena.store.Account;
import arena.ui.Keys;
import arena.ui.Screen;
import arena.ui.Text;
import arena.ui.Theme;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;

/**
 * The first screen: one direction of the navigation key per thing to do, so
 * that it works with the slider closed.
 */
public final class HomeScreen extends Screen {
    private static final int TILE_HEIGHT = 56;
    private static final int GAP = 3;
    /* Space kept at each side of a tile's label. */
    private static final int PADDING = 5;
    private static final String[] MIDDLE = {"Note", "Camera", "Channels"};
    private static final String[] SIDES = {"Gallery", "Voice"};

    private final Flow flow;
    private final App app;
    private final Runnable exit;
    /* Answer to the last key, shown instead of the status. */
    private String notice;

    public HomeScreen(Flow flow, Runnable exit) {
        this.flow = flow;
        app = flow.app;
        this.exit = exit;
    }

    public String title() {
        return "Are.na";
    }

    protected String badge() {
        String sending = app.sendBadge();
        return sending != null ? sending : app.isRefreshing() ? "syncing" : null;
    }

    protected String leftLabel() {
        return "Menu";
    }

    protected String rightLabel() {
        return "Exit";
    }

    protected void paint(Graphics g, int width, int height) {
        // Fonts differ between the phone and the emulator, so the tiles are sized
        // to their labels, with the smaller font if the larger cannot fit.
        Font font = Theme.MEDIUM;
        if (widest(font, MIDDLE) + 2 * (widest(font, SIDES) + GAP) + 6 * PADDING > width) {
            font = Theme.SMALL;
        }
        int middle = widest(font, MIDDLE) + 2 * PADDING;
        int side = widest(font, SIDES) + 2 * PADDING;
        int x = (width - middle) / 2;
        int left = x - GAP - side;
        int right = x + middle + GAP;
        int y = 14 + TILE_HEIGHT + GAP;
        g.setFont(font);
        tile(g, x, y - TILE_HEIGHT - GAP, middle, "Note", true);
        tile(g, left, y, side, "Gallery", false);
        tile(g, x, y, middle, "Camera", true);
        tile(g, right, y, side, "Voice", false);
        tile(g, x, y + TILE_HEIGHT + GAP, middle, "Channels", true);

        Account account = app.account();
        String status = notice;
        if (status == null) {
            status = account == null
                    ? "Not set up. Press the centre key to start." : app.status();
            String outbox = app.sendStatus();
            if (outbox.length() > 0) {
                status = outbox + "\n" + status;
            }
        }
        g.setFont(Theme.SMALL);
        g.setColor(Theme.MUTED);
        int top = y + 2 * TILE_HEIGHT + GAP + 8;
        Text.paragraph(g, status, Theme.MARGIN, top, width - 2 * Theme.MARGIN);
    }

    protected boolean key(int key) {
        notice = null;
        if (key == Keys.SOFT_LEFT) {
            ui().push(new MenuScreen(flow));
        } else if (key == Keys.SOFT_RIGHT) {
            exit.run();
        } else if (app.account() == null && (key == Keys.SELECT || key == Keys.DOWN)) {
            ui().push(new SetupScreen(app));
        } else if (key == Keys.DOWN) {
            ui().push(new ChannelsScreen(app));
        } else if (key == Keys.UP) {
            flow.writeNote();
        } else if (key == Keys.SELECT || key == Keys.CAMERA) {
            flow.camera();
        } else if (key == Keys.LEFT) {
            notice = "The gallery comes in a later version.";
        } else if (key == Keys.RIGHT) {
            notice = "Voice comes in a later version.";
        } else {
            return false;
        }
        return true;
    }

    private static int widest(Font font, String[] labels) {
        int width = 0;
        for (int i = 0; i < labels.length; i++) {
            width = Math.max(width, font.stringWidth(labels[i]));
        }
        return width;
    }

    private static void tile(Graphics g, int x, int y, int width, String label,
            boolean ready) {
        g.setColor(ready ? Theme.TEXT : Theme.LINE);
        g.drawRect(x, y, width - 1, TILE_HEIGHT - 1);
        g.setColor(ready ? Theme.TEXT : Theme.MUTED);
        g.drawString(label, x + width / 2,
                y + (TILE_HEIGHT - g.getFont().getHeight()) / 2,
                Graphics.TOP | Graphics.HCENTER);
    }
}
