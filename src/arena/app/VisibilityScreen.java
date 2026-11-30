package arena.app;

import arena.api.Channel;
import arena.ui.Keys;
import arena.ui.ListScreen;
import arena.ui.Theme;
import javax.microedition.lcdui.Graphics;

/** Who may see and add to a channel about to be made. Private comes first. */
final class VisibilityScreen extends ListScreen {
    private static final int[] CHOICES = {Channel.PRIVATE, Channel.CLOSED, Channel.OPEN};
    private static final String[] NAMES = {"Private", "Closed", "Open"};
    private static final String[] MEANINGS = {
        "Only you and collaborators see it",
        "All see it, collaborators add to it",
        "Anyone can see it and add to it",
    };
    private static final int[] COLORS = {Theme.PRIVATE, Theme.TEXT, Theme.OPEN};

    private final Flow flow;
    private final PickerScreen picker;
    private final String title;

    VisibilityScreen(Flow flow, PickerScreen picker, String title) {
        this.flow = flow;
        this.picker = picker;
        this.title = title;
    }

    public String title() {
        return title;
    }

    protected String leftLabel() {
        return "Create";
    }

    protected String footer() {
        return MEANINGS[Math.max(Math.min(selected, MEANINGS.length - 1), 0)];
    }

    protected int count() {
        return CHOICES.length;
    }

    protected void paintRow(Graphics g, int index, int width, int height) {
        g.setColor(COLORS[index]);
        g.drawString(NAMES[index], Theme.MARGIN, (height - Theme.MEDIUM.getHeight()) / 2,
                Graphics.TOP | Graphics.LEFT);
    }

    protected void chosen(int index) {
        ui().replace(this, new CreateScreen(flow, picker,
                flow.app.newChannel(title, CHOICES[index])));
    }

    protected boolean key(int key) {
        if (key == Keys.SOFT_LEFT) {
            chosen(selected);
            return true;
        }
        return super.key(key);
    }
}
