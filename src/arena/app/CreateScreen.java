package arena.app;

import arena.api.Channel;
import arena.net.HttpClient;
import arena.sync.ChannelCreation;
import arena.ui.Keys;
import arena.ui.Screen;
import arena.ui.Text;
import arena.ui.Theme;
import java.io.IOException;
import javax.microedition.lcdui.Graphics;

/**
 * Waits while a channel is made, then returns to the picker with it marked. The
 * capture is already stored, so giving up here loses nothing.
 */
final class CreateScreen extends Screen {
    private final Flow flow;
    private final PickerScreen picker;
    private final ChannelCreation creation;
    /* The connection of the try under way, or null. */
    private HttpClient http;
    private boolean started;
    private boolean cancelled;
    private volatile String problem;

    CreateScreen(Flow flow, PickerScreen picker, ChannelCreation creation) {
        this.flow = flow;
        this.picker = picker;
        this.creation = creation;
    }

    public String title() {
        return "New channel";
    }

    protected String leftLabel() {
        return problem != null ? "Retry" : null;
    }

    protected String rightLabel() {
        return problem != null ? "Back" : "Cancel";
    }

    protected void paint(Graphics g, int width, int height) {
        int x = Theme.MARGIN;
        int w = width - 2 * Theme.MARGIN;
        int y = Text.paragraph(g, creation.title, x, Theme.MARGIN, w) + 8;
        g.setFont(Theme.SMALL);
        String text = problem;
        g.setColor(text != null ? Theme.PRIVATE : Theme.MUTED);
        Text.paragraph(g, text != null ? text : "Creating it on Are.na...", x, y, w);
    }

    protected void shown() {
        synchronized (this) {
            if (started) {
                return;
            }
            started = true;
        }
        start();
    }

    protected boolean key(int key) {
        if (key == Keys.SOFT_RIGHT) {
            synchronized (this) {
                cancelled = true;
                if (http != null) {
                    http.abort();
                }
            }
            // Not used here, so that the screen is closed.
            return false;
        }
        if ((key == Keys.SOFT_LEFT || key == Keys.SELECT) && problem != null) {
            start();
            return true;
        }
        return false;
    }

    private void start() {
        final HttpClient client = flow.app.newApiClient();
        synchronized (this) {
            http = client;
            problem = null;
        }
        new Thread() {
            public void run() {
                try {
                    Channel made = flow.app.create(creation, client);
                    synchronized (CreateScreen.this) {
                        if (!cancelled) {
                            picker.added(made.id);
                            ui().remove(CreateScreen.this);
                        }
                    }
                } catch (IOException e) {
                    problem = e.getMessage();
                }
                ui().repaint();
            }
        }.start();
    }
}
