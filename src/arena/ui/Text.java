package arena.ui;

import java.util.Vector;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;

/** Fitting text into a width. */
public final class Text {
    private static final String MORE = "...";

    private Text() {
    }

    /** The text, shortened to end in "..." if it is wider than allowed. */
    public static String fit(String s, Font font, int width) {
        if (font.stringWidth(s) <= width) {
            return s;
        }
        int room = width - font.stringWidth(MORE);
        int n = s.length();
        while (n > 0 && font.substringWidth(s, 0, n) > room) {
            n--;
        }
        return s.substring(0, n) + MORE;
    }

    /** Splits at line feeds and spaces, and inside words that are too long. */
    public static Vector wrap(String s, Font font, int width) {
        Vector lines = new Vector();
        int start = 0;
        while (start <= s.length()) {
            int end = start;
            int space = -1;
            while (end < s.length() && s.charAt(end) != '\n'
                    && font.substringWidth(s, start, end - start + 1) <= width) {
                if (s.charAt(end) == ' ') {
                    space = end;
                }
                end++;
            }
            int next;
            if (end >= s.length() || s.charAt(end) == '\n') {
                next = end + 1;
            } else if (s.charAt(end) == ' ') {
                next = end + 1;
            } else if (space > start) {
                end = space;
                next = space + 1;
            } else {
                // A single character wider than the line still has to go somewhere.
                end = Math.max(end, start + 1);
                next = end;
            }
            lines.addElement(s.substring(start, end));
            start = next;
        }
        return lines;
    }

    /**
     * Draws wrapped text in the current font and colour.
     *
     * @return the y position below the last line
     */
    public static int paragraph(Graphics g, String s, int x, int y, int width) {
        Font font = g.getFont();
        Vector lines = wrap(s, font, width);
        for (int i = 0; i < lines.size(); i++) {
            g.drawString((String) lines.elementAt(i), x, y, Graphics.TOP | Graphics.LEFT);
            y += font.getHeight();
        }
        return y;
    }
}
