package arena.probe;

import arena.store.Entropy;
import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Display;
import javax.microedition.lcdui.Displayable;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;

/** Full-screen key code logger. Press # twice in a row to leave. */
class KeyCanvas extends Canvas {
    private final Display display;
    private final Displayable back;
    private final Entropy entropy;
    private final String[] log = new String[12];
    private int last;

    KeyCanvas(Display display, Displayable back, Entropy entropy) {
        this.entropy = entropy;
        this.display = display;
        this.back = back;
        setFullScreenMode(true);
    }

    protected void keyPressed(int code) {
        entropy.keyPressed(code);
        if (code == KEY_POUND && last == KEY_POUND) {
            display.setCurrent(back);
            return;
        }
        last = code;
        for (int i = log.length - 1; i > 0; i--) {
            log[i] = log[i - 1];
        }
        String name;
        try {
            name = getKeyName(code);
        } catch (IllegalArgumentException e) {
            name = "?";
        }
        log[0] = code + "  " + name;
        System.out.println("key " + log[0]);
        repaint();
    }

    protected void paint(Graphics g) {
        g.setColor(0xffffff);
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setColor(0x000000);
        Font f = g.getFont();
        int y = 2;
        g.drawString("## = back   random " + entropy.keyCount() + "/" + Entropy.KEYS_NEEDED,
                4, y, Graphics.TOP | Graphics.LEFT);
        for (int i = 0; i < log.length; i++) {
            y += f.getHeight();
            if (log[i] != null) {
                g.drawString(log[i], 4, y, Graphics.TOP | Graphics.LEFT);
            }
        }
    }
}
