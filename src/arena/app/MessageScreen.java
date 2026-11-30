package arena.app;

import arena.ui.Screen;
import arena.ui.Text;
import arena.ui.Theme;
import javax.microedition.lcdui.Graphics;

/** Some text to read. */
public class MessageScreen extends Screen {
    private final String title;
    private final String text;

    public MessageScreen(String title, String text) {
        this.title = title;
        this.text = text;
    }

    public String title() {
        return title;
    }

    protected void paint(Graphics g, int width, int height) {
        Text.paragraph(g, text, Theme.MARGIN, Theme.MARGIN, width - 2 * Theme.MARGIN);
    }
}
