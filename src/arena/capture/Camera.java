package arena.capture;

import javax.microedition.lcdui.Canvas;

/**
 * One use of the camera: open, any number of snapshots, close. Opening and
 * taking a picture can wait on a permission prompt, so neither belongs on the
 * UI thread.
 */
public interface Camera {
    /** Starts the viewfinder inside this part of the canvas. */
    void open(Canvas canvas, int x, int y, int width, int height) throws Exception;

    /** A JPEG, as close to this size as the camera allows. */
    byte[] snapshot(int width, int height) throws Exception;

    /** Never throws; safe after a failed open. */
    void close();
}
