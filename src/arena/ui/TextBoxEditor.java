package arena.ui;

import arena.app.Editor;
import javax.microedition.lcdui.Command;
import javax.microedition.lcdui.CommandListener;
import javax.microedition.lcdui.Display;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.TextBox;
import javax.microedition.lcdui.TextField;

/**
 * The phone's own text editor, so that its predictive input works. A canvas
 * cannot offer that.
 */
public final class TextBoxEditor implements Editor, CommandListener {
    private static final int MAX_LENGTH = 5000;

    private final Display display;
    private final Displayable back;

    private TextBox box;
    private Command done;
    private Listener listener;

    /** @param back what to show again afterwards */
    public TextBoxEditor(Display display, Displayable back) {
        this.display = display;
        this.back = back;
    }

    public synchronized void edit(String title, String text, String doneLabel,
            Listener listener) {
        TextBox fresh = new TextBox(title, null, MAX_LENGTH,
                TextField.ANY | TextField.INITIAL_CAPS_SENTENCE);
        // The phone may allow less than asked for.
        int room = fresh.getMaxSize();
        fresh.setString(text.length() <= room ? text : text.substring(0, room));
        done = new Command(doneLabel, Command.OK, 1);
        fresh.addCommand(done);
        fresh.addCommand(new Command("Back", Command.BACK, 1));
        fresh.setCommandListener(this);
        box = fresh;
        this.listener = listener;
        display.setCurrent(fresh);
    }

    public synchronized String current() {
        return box == null ? null : box.getString();
    }

    public void commandAction(Command command, Displayable from) {
        Listener target;
        String text;
        boolean entered;
        synchronized (this) {
            if (from != box) {
                return;
            }
            target = listener;
            text = box.getString();
            entered = command == done;
            box = null;
            listener = null;
        }
        // First, so that the listener may open another editor.
        display.setCurrent(back);
        if (entered) {
            target.entered(text);
        } else {
            target.cancelled(text);
        }
    }
}
