package arena.app;

import arena.api.Channel;
import arena.ui.Text;
import arena.ui.Theme;
import java.util.Vector;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;

/** Things several screens draw: tabs, channels in a list and wrapped text. */
final class Parts {
    private static final int GAP = 6;

    private Parts() {
    }

    static int tabsHeight() {
        return Theme.SMALL.getHeight() + 7;
    }

    /**
     * A strip of tabs. They are equally wide if every label fits so, even in
     * bold, and else as wide as their labels need. The one chosen is bold only if
     * all would fit in bold, so that choosing one never cuts it short or moves
     * the others.
     *
     * @param focused whether left and right change them just now
     */
    static void tabs(Graphics g, String[] labels, int current, boolean focused, int y,
            int width) {
        int strip = tabsHeight();
        if (focused) {
            g.setColor(Theme.HIGHLIGHT);
            g.fillRect(0, y, width, strip);
        }
        int count = labels.length;
        int widest = 0;
        int bold = 0;
        for (int i = 0; i < count; i++) {
            int w = Theme.BOLD.stringWidth(labels[i]) + GAP;
            widest = Math.max(widest, w);
            bold += w;
        }
        boolean strong = bold <= width;
        Font chosen = strong ? Theme.BOLD : Theme.SMALL;
        int needed = 0;
        int[] parts = new int[count];
        for (int i = 0; i < count; i++) {
            parts[i] = (strong ? Theme.BOLD : Theme.SMALL).stringWidth(labels[i]) + GAP;
            needed += parts[i];
        }
        int x = 0;
        for (int i = 0; i < count; i++) {
            // Equal parts, or what each needs and its share of what is over.
            int part = widest * count <= width ? width / count
                    : needed <= width ? parts[i] + (width - needed) / count : width / count;
            Font font = i == current ? chosen : Theme.SMALL;
            g.setFont(font);
            g.setColor(i == current ? Theme.TEXT : Theme.MUTED);
            g.drawString(Text.fit(labels[i], font, part), x + part / 2,
                    y + (strip - font.getHeight()) / 2, Graphics.TOP | Graphics.HCENTER);
            if (i == current) {
                g.fillRect(x + GAP / 2, y + strip - 2, part - GAP, 2);
            }
            x += part;
        }
        g.setColor(Theme.LINE);
        g.drawLine(0, y + strip, width, y + strip);
    }

    static int rowHeight() {
        return Theme.MEDIUM.getHeight() + 8;
    }

    /** A channel as lists show it: its name in its colour and how much is in it. */
    static void channel(Graphics g, Channel c, int y, int width, int height) {
        String number = String.valueOf(c.contents);
        g.setFont(Theme.MEDIUM);
        g.setColor(ChannelsScreen.color(c));
        Text.draw(g, Text.fit(c.title, Theme.MEDIUM,
                width - Theme.SMALL.stringWidth(number) - 3 * Theme.MARGIN),
                Theme.MARGIN, y + (height - Theme.MEDIUM.getHeight()) / 2,
                Graphics.TOP | Graphics.LEFT);
        g.setFont(Theme.SMALL);
        g.setColor(Theme.MUTED);
        g.drawString(number, width - Theme.MARGIN,
                y + (height - Theme.SMALL.getHeight()) / 2, Graphics.TOP | Graphics.RIGHT);
    }

    /** Adds a paragraph and the gap after it; nothing if there is no text. */
    static void paragraph(Vector lines, String text, Font font, int color, int width) {
        if (text.length() == 0) {
            return;
        }
        add(lines, text, font, color, width);
        lines.addElement(new Line(null, font, color));
    }

    /** Adds a paragraph with no gap after it. */
    static void add(Vector lines, String text, Font font, int color, int width) {
        Vector wrapped = Text.wrap(clean(text), font, width);
        for (int i = 0; i < wrapped.size(); i++) {
            lines.addElement(new Line((String) wrapped.elementAt(i), font, color));
        }
    }

    /** How much room the lines take. */
    static int height(Vector lines) {
        int total = 0;
        for (int i = 0; i < lines.size(); i++) {
            total += ((Line) lines.elementAt(i)).height();
        }
        return total;
    }

    /**
     * Draws the lines from y down, as far as they are above the bottom.
     *
     * @param center x is the middle of each line, not its start
     */
    static void lines(Graphics g, Vector lines, int x, int y, int bottom, boolean center) {
        for (int i = 0; i < lines.size() && y < bottom; i++) {
            Line line = (Line) lines.elementAt(i);
            if (line.text != null && y + line.height() > 0) {
                g.setFont(line.font);
                g.setColor(line.color);
                Text.draw(g, line.text, x, y,
                        Graphics.TOP | (center ? Graphics.HCENTER : Graphics.LEFT));
            }
            y += line.height();
        }
    }

    /* Without the characters the phone cannot show. */
    private static String clean(String s) {
        if (s.indexOf('\r') < 0 && s.indexOf('\t') < 0) {
            return s;
        }
        StringBuffer out = new StringBuffer(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\r') {
                out.append(c == '\t' ? ' ' : c);
            }
        }
        return out.toString();
    }

    /* One line of words, or the gap after a paragraph if the text is null. */
    private static final class Line {
        final String text;
        final Font font;
        final int color;

        Line(String text, Font font, int color) {
            this.text = text;
            this.font = font;
            this.color = color;
        }

        int height() {
            return text == null ? GAP : font.getHeight();
        }
    }
}
