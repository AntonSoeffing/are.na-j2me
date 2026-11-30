package arena.ui;

import javax.microedition.lcdui.Font;

/** Colours and fonts: black on white, as on Are.na. */
public final class Theme {
    public static final int BACKGROUND = 0xffffff;
    public static final int TEXT = 0x000000;
    public static final int MUTED = 0x767676;
    public static final int LINE = 0xd6d6d6;
    public static final int HIGHLIGHT = 0xe8e8e8;
    /* Are.na's colours for open and private channels. */
    public static final int OPEN = 0x17802b;
    public static final int PRIVATE = 0xb60202;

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
