package arena.ui;

import javax.microedition.lcdui.Font;

/**
 * Colours and fonts, light or dark as on Are.na. The colours change with the
 * theme, so whatever keeps one has to be made again after that.
 */
public final class Theme {
    public static int BACKGROUND;
    public static int TEXT;
    public static int MUTED;
    public static int LINE;
    public static int HIGHLIGHT;
    /* Are.na's colours for open and private channels. */
    public static int OPEN;
    public static int PRIVATE;

    private static boolean dark;

    static {
        setDark(false);
    }

    public static boolean isDark() {
        return dark;
    }

    public static void setDark(boolean on) {
        dark = on;
        BACKGROUND = on ? 0x000000 : 0xffffff;
        TEXT = on ? 0xe5e5e5 : 0x000000;
        MUTED = on ? 0x999999 : 0x767676;
        LINE = on ? 0x333333 : 0xd6d6d6;
        HIGHLIGHT = on ? 0x2a2a2a : 0xe8e8e8;
        OPEN = on ? 0x98dc89 : 0x17802b;
        PRIVATE = on ? 0xeb6864 : 0xb60202;
    }

    public static final int MARGIN = 6;
    /*
     * Width at the right of the title bar left empty: the W910i draws its
     * network icon there, over a full-screen canvas.
     */
    public static final int CORNER = 30;

    public static final Font SMALL =
            Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_PLAIN, Font.SIZE_SMALL);
    public static final Font MEDIUM =
            Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_PLAIN, Font.SIZE_MEDIUM);
    public static final Font BOLD =
            Font.getFont(Font.FACE_PROPORTIONAL, Font.STYLE_BOLD, Font.SIZE_MEDIUM);

    private Theme() {
    }
}
