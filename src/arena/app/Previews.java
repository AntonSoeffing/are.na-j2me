package arena.app;

import arena.files.PhoneFiles;
import arena.media.Exif;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;
import javax.microedition.lcdui.game.Sprite;

/**
 * Pictures made small enough to show, and the right way round. Reading and
 * decoding take a while, so do not call these on the UI thread.
 */
public final class Previews {
    /* The largest file that is decoded whole. */
    private static final int DECODE_LIMIT = 1024 * 1024;
    /* How to draw a stored picture for each Exif orientation, from 1 to 8. */
    private static final int[] TRANSFORMS = {Sprite.TRANS_NONE, Sprite.TRANS_NONE,
        Sprite.TRANS_MIRROR, Sprite.TRANS_ROT180, Sprite.TRANS_MIRROR_ROT180,
        Sprite.TRANS_MIRROR_ROT270, Sprite.TRANS_ROT90, Sprite.TRANS_MIRROR_ROT90,
        Sprite.TRANS_ROT270};

    private Previews() {
    }

    /**
     * A small view of a picture file: made from the small picture inside it, or
     * else from all of it if it is not large.
     *
     * @param turn quarters clockwise the user has turned it
     */
    static Image small(String url, int size, int width, int height, int turn)
            throws IOException {
        Exif exif = inside(url);
        byte[] data = exif.thumbnail != null ? exif.thumbnail : whole(url, size);
        return fit(data, Exif.turned(exif.orientation, turn), width, height);
    }

    /**
     * The best view of a picture file, to be turned at will: from all of it if
     * that can be done, as the small picture inside is often smaller than the
     * screen.
     *
     * @param side the longest side it may have
     */
    static Stored large(String url, int size, int side) throws IOException {
        Exif exif = inside(url);
        try {
            return new Stored(fit(whole(url, size), 1, side, side), exif.orientation);
        } catch (Throwable e) {
            if (exif.thumbnail == null) {
                throw new IOException("No preview");
            }
            return new Stored(fit(exif.thumbnail, 1, side, side), exif.orientation);
        }
    }

    /**
     * A picture from the bytes of a whole file, made to fit.
     *
     * @param turn quarters clockwise on top of what the file says
     */
    static Image decode(byte[] data, int width, int height, int turn) throws IOException {
        Exif exif = Exif.read(new ByteArrayInputStream(data));
        return fit(data, Exif.turned(exif.orientation, turn), width, height);
    }

    /** The picture drawn as its Exif orientation, from 1 to 8, asks. */
    public static Image orient(Image stored, int orientation) {
        if (orientation <= 1 || orientation >= TRANSFORMS.length) {
            return stored;
        }
        return Image.createImage(stored, 0, 0, stored.getWidth(), stored.getHeight(),
                TRANSFORMS[orientation]);
    }

    private static Image fit(byte[] data, int orientation, int width, int height) {
        // From 5 on, the sides change places.
        boolean sideways = orientation >= 5;
        Image stored = Image.createImage(data, 0, data.length);
        return orient(scale(stored, sideways ? height : width, sideways ? width : height),
                orientation);
    }

    private static Exif inside(String url) throws IOException {
        InputStream in = PhoneFiles.open(url);
        try {
            return Exif.read(in);
        } finally {
            in.close();
        }
    }

    private static byte[] whole(String url, int size) throws IOException {
        if (size > DECODE_LIMIT) {
            throw new IOException("Too large");
        }
        byte[] all = new byte[size];
        InputStream in = PhoneFiles.open(url);
        try {
            int done = 0;
            while (done < all.length) {
                int n = in.read(all, done, all.length - done);
                if (n < 0) {
                    throw new IOException("The file has changed");
                }
                done += n;
            }
        } finally {
            in.close();
        }
        return all;
    }

    /* The picture made to fit, by taking the nearest pixels. */
    private static Image scale(Image source, int width, int height) {
        int sw = source.getWidth();
        int sh = source.getHeight();
        if (sw <= width && sh <= height) {
            return source;
        }
        int w = width;
        int h = sh * width / sw;
        if (h > height) {
            h = height;
            w = sw * height / sh;
        }
        w = Math.max(w, 1);
        h = Math.max(h, 1);
        Image result = Image.createImage(w, h);
        Graphics g = result.getGraphics();
        int[] from = new int[sw];
        int[] to = new int[w];
        for (int y = 0; y < h; y++) {
            source.getRGB(from, 0, sw, 0, y * sh / h, sw, 1);
            for (int x = 0; x < w; x++) {
                to[x] = from[x * sw / w];
            }
            // What is see-through stays white.
            g.drawRGB(to, 0, w, 0, y, w, 1, true);
        }
        return result;
    }

    /** A picture as its file stores it, and which way round it belongs. */
    static final class Stored {
        private final Image image;
        private final int orientation;

        private Stored(Image image, int orientation) {
            this.image = image;
            this.orientation = orientation;
        }

        /** The picture to show after turning it this many quarters clockwise. */
        Image turned(int quarters) {
            return orient(image, Exif.turned(orientation, quarters));
        }
    }
}
