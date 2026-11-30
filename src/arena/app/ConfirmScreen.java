package arena.app;

import arena.ui.Keys;

/** A question. Only the left soft key says yes, so it is not pressed by habit. */
public final class ConfirmScreen extends MessageScreen {
    private final String yes;
    private final String no;
    private final Runnable action;

    public ConfirmScreen(String title, String question, String yes, String no, Runnable action) {
        super(title, question);
        this.yes = yes;
        this.no = no;
        this.action = action;
    }

    protected String leftLabel() {
        return yes;
    }

    protected String rightLabel() {
        return no;
    }

    protected boolean key(int key) {
        if (key != Keys.SOFT_LEFT) {
            return false;
        }
        ui().remove(this);
        action.run();
        return true;
    }
}
