package arena.app;

import arena.media.FileNames;
import arena.store.Item;
import arena.ui.Keys;
import arena.ui.ListScreen;
import arena.ui.Text;
import arena.ui.Theme;
import java.util.Calendar;
import java.util.Date;
import javax.microedition.lcdui.Graphics;

/** The captures and connections not yet on Are.na, newest first. */
final class OutboxScreen extends ListScreen {
    private final Flow flow;
    /* What is on screen, to keep the selection when items come and go. */
    private Item[] shown = new Item[0];

    OutboxScreen(Flow flow) {
        this.flow = flow;
    }

    public String title() {
        return "Outbox";
    }

    protected String badge() {
        int n = flow.app.outbox.all().length;
        return n > 0 ? String.valueOf(n) : null;
    }

    protected String leftLabel() {
        return flow.app.outbox.count(Item.QUEUED) > 0 ? "Send now" : null;
    }

    protected String footer() {
        String status = flow.app.sendStatus();
        return status.length() > 0 ? status : null;
    }

    protected String emptyText() {
        return "Nothing waiting. What has been sent leaves this list.";
    }

    protected int count() {
        return latest().length;
    }

    protected void paintRow(Graphics g, int index, int width, int height) {
        if (index >= shown.length) {
            return;
        }
        Item item = shown[index];
        String state = state(flow, item);
        int y = (height - Theme.MEDIUM.getHeight()) / 2;
        Text.draw(g, Text.fit(name(item), Theme.MEDIUM,
                width - Theme.SMALL.stringWidth(state) - 3 * Theme.MARGIN),
                Theme.MARGIN, y, Graphics.TOP | Graphics.LEFT);
        g.setFont(Theme.SMALL);
        g.setColor(item.state == Item.FAILED ? Theme.PRIVATE : Theme.MUTED);
        g.drawString(state, width - Theme.MARGIN, (height - Theme.SMALL.getHeight()) / 2,
                Graphics.TOP | Graphics.RIGHT);
    }

    protected void chosen(int index) {
        ui().push(new ItemScreen(flow, shown[index]));
    }

    protected boolean key(int key) {
        if (key == Keys.SOFT_LEFT) {
            flow.app.uploader.kick();
            return true;
        }
        latest();
        return super.key(key);
    }

    private Item[] latest() {
        Item[] items = flow.app.outbox.all();
        if (selected < shown.length) {
            Item chosen = shown[selected];
            for (int i = 0; i < items.length; i++) {
                if (items[i] == chosen) {
                    selected = i;
                    break;
                }
            }
        }
        shown = items;
        return items;
    }

    static String name(Item item) {
        if (item.title.length() > 0) {
            return item.title;
        }
        if (item.kind == Item.NOTE) {
            return item.text.replace('\n', ' ');
        }
        if (item.kind == Item.CONNECT) {
            String what = item.removals.length == 0 ? "Connect: "
                    : item.channels.length == 0 ? "Disconnect: " : "Change: ";
            return what + item.text;
        }
        if (item.kind == Item.FILE) {
            return FileNames.last(item.file);
        }
        Calendar when = Calendar.getInstance();
        when.setTime(new Date(item.created));
        int minute = when.get(Calendar.MINUTE);
        return (item.kind == Item.VOICE ? "Voice " : "Photo ") + when.get(Calendar.HOUR_OF_DAY)
                + ":" + (minute < 10 ? "0" : "") + minute;
    }

    static String state(Flow flow, Item item) {
        if (item.removed) {
            return "sent";
        }
        if (flow.app.uploader.sending() == item) {
            int percent = flow.app.uploader.percent();
            return percent < 0 ? "sending" : percent + "%";
        }
        return item.state == Item.DRAFT ? "draft"
                : item.state == Item.FAILED ? "failed" : "queued";
    }
}
