package arena.app;

import arena.media.FileNames;
import arena.store.Item;
import arena.ui.ListScreen;
import arena.ui.Theme;
import java.io.IOException;
import java.util.Vector;
import javax.microedition.lcdui.Graphics;

/** What can be done with one capture or connection in the outbox. */
final class ItemScreen extends ListScreen {
    private static final String CHANNELS = "Choose channels";
    private static final String RETRY = "Try again";
    private static final String PHOTO = "Show photo";
    private static final String PICTURE = "Show picture";
    private static final String PLAY = "Play";
    private static final String TEXT = "Edit text";
    private static final String TITLE = "Title and description";
    private static final String DELETE = "Delete";

    private final Flow flow;
    private final Item item;

    ItemScreen(Flow flow, Item item) {
        this.flow = flow;
        this.item = item;
    }

    public String title() {
        return OutboxScreen.name(item);
    }

    protected String badge() {
        return OutboxScreen.state(flow, item);
    }

    protected String footer() {
        if (item.removed) {
            return null;
        }
        // The reason it was refused says more than the doubt does.
        if (item.maybeSent && item.state != Item.FAILED) {
            return "May be sent. Checked before resending.";
        }
        return item.problem.length() > 0 ? item.problem : null;
    }

    protected String emptyText() {
        return "This has left the outbox.";
    }

    protected int count() {
        return actions().size();
    }

    protected void paintRow(Graphics g, int index, int width, int height) {
        Vector actions = actions();
        if (index < actions.size()) {
            g.drawString((String) actions.elementAt(index), Theme.MARGIN,
                    (height - Theme.MEDIUM.getHeight()) / 2, Graphics.TOP | Graphics.LEFT);
        }
    }

    protected void chosen(int index) {
        String action = (String) actions().elementAt(index);
        if (action == CHANNELS) {
            flow.choose(item, null);
        } else if (action == RETRY) {
            try {
                flow.app.outbox.retry(item);
                flow.app.uploader.kick();
                ui().remove(this);
            } catch (IOException e) {
                ui().push(new MessageScreen("Not saved", e.getMessage()));
            }
        } else if (action == PHOTO || action == PICTURE || action == PLAY) {
            flow.show(item);
        } else if (action == TEXT) {
            flow.editNote(item, false);
        } else if (action == TITLE) {
            flow.editTitle(item);
        } else {
            String question = item.kind == Item.CONNECT
                    ? "Drop what is left of this change? What is done stays done."
                    : flow.app.uploader.sending() == item || item.maybeSent
                    ? "Delete this capture? It may still appear on Are.na."
                    : "Delete this capture? It has not been sent.";
            ui().push(new ConfirmScreen("Delete", question, "Delete", "Keep", new Runnable() {
                public void run() {
                    flow.app.delete(item);
                    ui().remove(ItemScreen.this);
                }
            }));
        }
    }

    private Vector actions() {
        Vector actions = new Vector();
        if (item.removed) {
            return actions;
        }
        // While it is being sent, or may have arrived, it must stay as it is.
        boolean settled = flow.app.uploader.sending() != item && !item.maybeSent;
        // What a block is to be connected to is chosen at the block.
        if (settled && item.kind != Item.CONNECT) {
            actions.addElement(CHANNELS);
        }
        if (item.state == Item.FAILED) {
            actions.addElement(RETRY);
        }
        // A video cannot be shown.
        if (item.kind != Item.NOTE && item.kind != Item.CONNECT
                && !(item.kind == Item.FILE && FileNames.videoType(item.file) != null)) {
            actions.addElement(item.kind == Item.VOICE ? PLAY
                    : item.kind == Item.FILE ? PICTURE : PHOTO);
        }
        if (settled) {
            if (item.kind == Item.NOTE) {
                actions.addElement(TEXT);
            }
            if (item.kind != Item.CONNECT) {
                actions.addElement(TITLE);
            }
        }
        actions.addElement(DELETE);
        return actions;
    }
}
