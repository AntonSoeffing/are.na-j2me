package arena.app;

import arena.store.Entropy;
import arena.store.TokenFile;
import arena.ui.Keys;
import arena.ui.Screen;
import arena.ui.Text;
import arena.ui.Theme;
import java.io.IOException;
import javax.microedition.lcdui.Graphics;

/** Collects key presses for the random pool, then imports the token file. */
public final class SetupScreen extends Screen implements Runnable {
    private final App app;
    private volatile boolean importing;
    private volatile String message;

    public SetupScreen(App app) {
        this.app = app;
    }

    public String title() {
        return "Set up";
    }

    protected String leftLabel() {
        return app.entropy.isReady() && !importing ? "Import" : null;
    }

    protected void paint(Graphics g, int width, int height) {
        int x = Theme.MARGIN;
        int w = width - 2 * Theme.MARGIN;
        int keys = app.entropy.keyCount();

        g.setFont(Theme.SMALL);
        int y = Text.paragraph(g,
                "1. Press any keys, at an uneven pace. Their timing makes the"
                + " connection secure.", x, Theme.MARGIN, w) + 4;
        g.setColor(Theme.LINE);
        g.drawRect(x, y, w - 1, 9);
        g.setColor(app.entropy.isReady() ? Theme.OPEN : Theme.TEXT);
        g.fillRect(x + 2, y + 2, (w - 4) * keys / Entropy.KEYS_NEEDED, 6);
        y += 13;
        g.setColor(Theme.MUTED);
        g.drawString(keys + " of " + Entropy.KEYS_NEEDED, x, y, Graphics.TOP | Graphics.LEFT);
        y += Theme.SMALL.getHeight() + 8;

        g.setColor(Theme.TEXT);
        y = Text.paragraph(g, "2. Put your Are.na access token in a file named "
                + TokenFile.NAME + " and copy it to the phone's \"other\" folder.",
                x, y, w) + 8;
        y = Text.paragraph(g, "3. Choose Import.", x, y, w) + 8;

        String text = importing ? "Reading the file..." : message;
        if (text != null) {
            g.setColor(Theme.PRIVATE);
            Text.paragraph(g, text, x, y, w);
        }
    }

    protected boolean key(int key) {
        if (key != Keys.SOFT_LEFT && key != Keys.SELECT) {
            return false;
        }
        if (app.entropy.isReady() && !importing) {
            importing = true;
            message = null;
            // File access may show a prompt, which must not block the UI thread.
            new Thread(this).start();
        }
        return true;
    }

    public void run() {
        try {
            final String url = app.importToken();
            app.refresh();
            ui().replace(this, new ConfirmScreen("Token imported",
                    "Delete " + path(url) + " from the phone? The app has its own copy now.",
                    "Delete", "Keep", new Runnable() {
                        public void run() {
                            delete(url);
                        }
                    }));
        } catch (IOException e) {
            message = e.getMessage();
        } catch (SecurityException e) {
            message = "File access was not allowed";
        } catch (Throwable e) {
            message = "Error: " + e;
        } finally {
            importing = false;
            ui().repaint();
        }
    }

    private void delete(final String url) {
        new Thread() {
            public void run() {
                try {
                    TokenFile.delete(url);
                } catch (Exception e) {
                    ui().push(new MessageScreen("Not deleted",
                            "Delete " + path(url) + " yourself. " + e));
                }
            }
        }.start();
    }

    /* A file URL as the user would know the file. */
    private static String path(String url) {
        return url.startsWith("file:///") ? url.substring(8) : url;
    }
}
