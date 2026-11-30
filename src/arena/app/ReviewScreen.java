package arena.app;

import arena.store.Item;
import arena.ui.Keys;
import arena.ui.Screen;
import arena.ui.Text;
import arena.ui.Theme;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

/** A look at a photo before it goes anywhere. */
final class ReviewScreen extends Screen {
    private final Flow flow;
    private final Item item;
    /* Just taken, so going back means taking it again. */
    private final boolean fresh;
    private boolean loading;
    private volatile Image preview;
    private volatile String notice;

    ReviewScreen(Flow flow, Item item, boolean fresh) {
        this.flow = flow;
        this.item = item;
        this.fresh = fresh;
    }

    public String title() {
        return "Photo";
    }

    protected String badge() {
        return item.size / 1024 + " KB";
    }

    protected String leftLabel() {
        return settled() ? "Channels" : null;
    }

    protected String rightLabel() {
        return fresh ? "Retake" : "Back";
    }

    protected void paint(Graphics g, int width, int height) {
        int line = Theme.SMALL.getHeight();
        int room = height - 2 * line - 6;
        Image picture = preview;
        g.setFont(Theme.SMALL);
        if (picture != null) {
            g.drawImage(picture, width / 2, room / 2, Graphics.HCENTER | Graphics.VCENTER);
        } else {
            g.setColor(Theme.MUTED);
            g.drawString(notice != null ? notice : "Loading...", width / 2, room / 2,
                    Graphics.TOP | Graphics.HCENTER);
        }
        if (settled()) {
            int last = flow.lastChannels().length;
            String keys = (last > 0 ? "# same as last (" + last + ")   " : "") + "* title";
            g.setColor(Theme.MUTED);
            g.drawString(keys, Theme.MARGIN, height - line, Graphics.TOP | Graphics.LEFT);
        }
        if (item.title.length() > 0) {
            g.setColor(Theme.TEXT);
            g.drawString(Text.fit(item.title, Theme.SMALL, width - 2 * Theme.MARGIN),
                    Theme.MARGIN, height - 2 * line - 2, Graphics.TOP | Graphics.LEFT);
        }
    }

    protected void shown() {
        synchronized (this) {
            if (loading) {
                return;
            }
            loading = true;
        }
        final int width = flow.ui.getWidth();
        final int height = flow.ui.contentHeight() - 2 * Theme.SMALL.getHeight() - 6;
        // Decoding a large picture takes a while.
        new Thread() {
            public void run() {
                try {
                    byte[] jpeg = flow.app.outbox.photo(item);
                    preview = scale(Image.createImage(jpeg, 0, jpeg.length), width, height);
                } catch (Throwable e) {
                    // The picture may be too large to decode; it can still be sent.
                    notice = "No preview";
                }
                flow.ui.repaint();
            }
        }.start();
    }

    protected boolean key(int key) {
        if (key == Keys.SOFT_LEFT || key == Keys.SELECT) {
            if (settled()) {
                flow.choose(item, null);
            }
        } else if (key == '#') {
            if (settled()) {
                flow.sendAsLast(item);
            }
        } else if (key == '*') {
            if (settled()) {
                flow.editTitle(item);
            }
        } else if (fresh && (key == Keys.SOFT_RIGHT || key == Keys.CLEAR)) {
            flow.retake(this, item);
        } else if (key != Keys.CAMERA) {
            // The side button is easily pressed by accident; it does nothing here.
            return false;
        }
        return true;
    }

    /* Still ours to change: not gone, going or possibly arrived. */
    private boolean settled() {
        return !item.removed && !item.maybeSent && flow.app.uploader.sending() != item;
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
            g.drawRGB(to, 0, w, 0, y, w, 1, false);
        }
        return result;
    }
}
