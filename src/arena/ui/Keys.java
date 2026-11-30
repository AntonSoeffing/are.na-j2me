package arena.ui;

import javax.microedition.lcdui.Canvas;

/**
 * What screens receive for a key press: one of these, or the character on a
 * keypad key ('0' to '9', '*', '#'). Codes are the W910i's.
 */
public final class Keys {
    public static final int OTHER = 0;
    public static final int UP = -101;
    public static final int DOWN = -102;
    public static final int LEFT = -103;
    public static final int RIGHT = -104;
    public static final int SELECT = -105;
    public static final int SOFT_LEFT = -106;
    public static final int SOFT_RIGHT = -107;
    public static final int CLEAR = -108;
    public static final int PAGE_UP = -109;
    public static final int PAGE_DOWN = -110;
    public static final int CAMERA = -111;

    private Keys() {
    }

    static int of(Canvas canvas, int code) {
        switch (code) {
        case -6:
            return SOFT_LEFT;
        case -7:
            return SOFT_RIGHT;
        case -8:
            return CLEAR;
        case -36:
            return PAGE_UP;
        case -37:
            return PAGE_DOWN;
        case -24:
            return CAMERA;
        default:
        }
        // Before the game actions: 2, 4, 5, 6 and 8 have those as well.
        if (code >= ' ' && code < 127) {
            return code;
        }
        int action;
        try {
            action = canvas.getGameAction(code);
        } catch (IllegalArgumentException e) {
            return OTHER;
        }
        switch (action) {
        case Canvas.UP:
            return UP;
        case Canvas.DOWN:
            return DOWN;
        case Canvas.LEFT:
            return LEFT;
        case Canvas.RIGHT:
            return RIGHT;
        case Canvas.FIRE:
            return SELECT;
        default:
            return OTHER;
        }
    }
}
