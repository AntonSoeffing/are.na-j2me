package arena.capture;

import java.io.IOException;
import javax.microedition.lcdui.Canvas;
import javax.microedition.media.Manager;
import javax.microedition.media.MediaException;
import javax.microedition.media.Player;
import javax.microedition.media.control.VideoControl;

/** The phone's camera through the Mobile Media API. */
public final class MmapiCamera implements Camera {
    private Player player;
    private VideoControl video;

    public void open(Canvas canvas, int x, int y, int width, int height) throws Exception {
        player = Manager.createPlayer("capture://video");
        player.realize();
        video = (VideoControl) player.getControl("VideoControl");
        if (video == null) {
            throw new IOException("No viewfinder on this phone");
        }
        video.initDisplayMode(VideoControl.USE_DIRECT_VIDEO, canvas);
        place(x, y, width, height);
        video.setVisible(true);
        player.start();
    }

    public byte[] snapshot(int width, int height) throws Exception {
        try {
            return video.getSnapshot("encoding=jpeg&width=" + width + "&height=" + height);
        } catch (MediaException e) {
            // A size the camera does not have: take what it gives.
            return video.getSnapshot("encoding=jpeg");
        }
    }

    public void close() {
        if (video != null) {
            try {
                video.setVisible(false);
            } catch (Exception ignored) {
            }
            video = null;
        }
        if (player != null) {
            player.close();
            player = null;
        }
    }

    /* The largest picture of the camera's shape that fits, centred. */
    private void place(int x, int y, int width, int height) throws MediaException {
        int sourceWidth = video.getSourceWidth();
        int sourceHeight = video.getSourceHeight();
        int w = width;
        int h = height;
        if (sourceWidth > 0 && sourceHeight > 0) {
            if (width * sourceHeight <= height * sourceWidth) {
                h = width * sourceHeight / sourceWidth;
            } else {
                w = height * sourceWidth / sourceHeight;
            }
        }
        video.setDisplaySize(w, h);
        video.setDisplayLocation(x + (width - w) / 2, y + (height - h) / 2);
    }
}
