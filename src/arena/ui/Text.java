package arena.ui;

import arena.media.EmojiSet;
import java.io.IOException;
import java.io.InputStream;
import java.util.Vector;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

/**
 * Measuring, fitting and drawing text. The phone's fonts have no emoji, so
 * those are drawn from the pictures that come with the app. All text that can
 * hold what a person wrote must go through here.
 */
public final class Text {
    private static final String MORE = "...";
    /* The side of an emoji's picture, and the room it takes in a line. */
    private static final int PICTURE = 16;
    private static final int ADVANCE = PICTURE + 1;
    private static final int PER_SHEET = 256;
    private static final int COLUMNS = 16;
    /* Sheets held at a time; each takes about 200 KB. */
    private static final int KEPT = 3;

    private static EmojiSet emoji;
    private static final Image[] sheets = new Image[KEPT];
    private static final int[] numbers = new int[KEPT];
    /* The place to be filled next. */
    private static int oldest;

    private Text() {
    }

    /** How wide the text is when drawn. */
    public static int width(String s, Font font) {
        return width(s, 0, s.length(), font);
    }

    private static int width(String s, int from, int to, Font font) {
        EmojiSet set = emoji();
        int width = 0;
        int plain = from;
        int i = from;
        while (i < to) {
            int match = set.match(s, i);
            if (match < 0) {
                i++;
                continue;
            }
            if (i > plain) {
                width += font.substringWidth(s, plain, i - plain);
            }
            width += EmojiSet.picture(match) < 0 ? 0 : ADVANCE;
            i += EmojiSet.length(match);
            plain = i;
        }
        if (to > plain) {
            width += font.substringWidth(s, plain, to - plain);
        }
        return width;
    }

    /**
     * Draws a line in the current font and colour.
     *
     * @param anchor as for Graphics.drawString, with TOP or BOTTOM
     */
    public static void draw(Graphics g, String s, int x, int y, int anchor) {
        EmojiSet set = emoji();
        int i = 0;
        while (i < s.length() && set.match(s, i) < 0) {
            i++;
        }
        if (i == s.length()) {
            g.drawString(s, x, y, anchor);
            return;
        }
        Font font = g.getFont();
        if ((anchor & Graphics.HCENTER) != 0) {
            x -= width(s, font) / 2;
        } else if ((anchor & Graphics.RIGHT) != 0) {
            x -= width(s, font);
        }
        if ((anchor & Graphics.BOTTOM) != 0) {
            y -= font.getHeight();
        }
        int plain = 0;
        while (i < s.length()) {
            int match = set.match(s, i);
            if (match < 0) {
                i++;
                continue;
            }
            x = plain(g, s, plain, i, x, y);
            int picture = EmojiSet.picture(match);
            if (picture >= 0) {
                picture(g, picture, x, y + (font.getHeight() - PICTURE) / 2);
                x += ADVANCE;
            }
            i += EmojiSet.length(match);
            plain = i;
        }
        plain(g, s, plain, s.length(), x, y);
    }

    /* Draws the characters from..to and returns where the next ones go. */
    private static int plain(Graphics g, String s, int from, int to, int x, int y) {
        if (to <= from) {
            return x;
        }
        g.drawSubstring(s, from, to - from, x, y, Graphics.TOP | Graphics.LEFT);
        return x + g.getFont().substringWidth(s, from, to - from);
    }

    private static void picture(Graphics g, int number, int x, int y) {
        Image sheet = sheet(number / PER_SHEET);
        int at = number % PER_SHEET;
        int left = at % COLUMNS * PICTURE;
        int top = at / COLUMNS * PICTURE;
        if (sheet != null && top + PICTURE <= sheet.getHeight()) {
            g.drawRegion(sheet, left, top, PICTURE, PICTURE, 0, x, y,
                    Graphics.TOP | Graphics.LEFT);
        }
    }

    private static synchronized EmojiSet emoji() {
        if (emoji == null) {
            emoji = EmojiSet.none();
            try {
                InputStream in = Text.class.getResourceAsStream("/emoji/index.bin");
                if (in != null) {
                    try {
                        emoji = EmojiSet.read(in);
                    } finally {
                        in.close();
                    }
                }
            } catch (IOException ignored) {
                // Without it, emoji look as the font has them.
            }
        }
        return emoji;
    }

    /* The sheet with this number, or null if it cannot be loaded. */
    private static synchronized Image sheet(int number) {
        for (int i = 0; i < KEPT; i++) {
            if (sheets[i] != null && numbers[i] == number) {
                return sheets[i];
            }
        }
        try {
            Image sheet = Image.createImage("/emoji/" + number + ".png");
            sheets[oldest] = sheet;
            numbers[oldest] = number;
            oldest = (oldest + 1) % KEPT;
            return sheet;
        } catch (IOException e) {
            return null;
        } catch (OutOfMemoryError e) {
            return null;
        }
    }

    /* How many characters stay together from this place on. */
    private static int step(String s, int at) {
        int match = emoji().match(s, at);
        if (match >= 0) {
            return EmojiSet.length(match);
        }
        // The two halves of a character that has no picture.
        char c = s.charAt(at);
        return c >= 0xd800 && c < 0xdc00 && at + 1 < s.length() ? 2 : 1;
    }

    /** The text, shortened to end in "..." if it is wider than allowed. */
    public static String fit(String s, Font font, int width) {
        if (width(s, font) <= width) {
            return s;
        }
        int room = width - font.stringWidth(MORE);
        int used = 0;
        int n = 0;
        while (n < s.length()) {
            int next = n + step(s, n);
            used += width(s, n, next, font);
            if (used > room) {
                break;
            }
            n = next;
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
            int used = 0;
            while (end < s.length() && s.charAt(end) != '\n') {
                int next = end + step(s, end);
                // Measured one at a time, which spares a long text repeated work.
                used += width(s, end, next, font);
                if (used > width) {
                    break;
                }
                if (s.charAt(end) == ' ') {
                    space = end;
                }
                end = next;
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
                if (end == start) {
                    end = start + step(s, start);
                }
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
            draw(g, (String) lines.elementAt(i), x, y, Graphics.TOP | Graphics.LEFT);
            y += font.getHeight();
        }
        return y;
    }
}
