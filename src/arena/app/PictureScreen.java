package arena.app;

import arena.files.Picture;
import arena.media.FileNames;
import arena.ui.Keys;
import arena.ui.Screen;
import arena.ui.Theme;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

/**
 * One picture of the gallery, larger. Here it can be marked, and turned with the
 * left and right keys.
 */
final class PictureScreen extends Screen {
    private final Flow flow;
    private final GalleryScreen gallery;
    private final int index;
    private final Picture picture;
    /* Only a JPEG file can say which way round it belongs. */
    private final boolean turns;
    private boolean loading;
    /* Null until the picture has been read. */
    private Previews.Stored stored;
    private Image view;
    private String notice;
    /* Answer to the last key, shown instead of the date. */
    private String answer;

    PictureScreen(Flow flow, GalleryScreen gallery, int index, Picture picture) {
        this.flow = flow;
        this.gallery = gallery;
        this.index = index;
        this.picture = picture;
        turns = "image/jpeg".equals(FileNames.pictureType(picture.name));
    }

    public String title() {
        return picture.name;
    }

    protected String badge() {
        return GalleryScreen.size(picture.size);
    }

    protected String leftLabel() {
        return gallery.isMarked(index) ? "Unmark" : "Mark";
    }

    protected synchronized void paint(Graphics g, int width, int height) {
        int line = Theme.SMALL.getHeight();
        int room = height - line - 4;
        g.setFont(Theme.SMALL);
        if (view != null) {
            g.drawImage(view, width / 2, room / 2, Graphics.HCENTER | Graphics.VCENTER);
        } else {
            g.setColor(Theme.MUTED);
            g.drawString(notice != null ? notice : "Loading...", width / 2, room / 2,
                    Graphics.TOP | Graphics.HCENTER);
        }
        g.setColor(Theme.MUTED);
        String about = answer != null ? answer : GalleryScreen.date(picture.modified)
                + (gallery.isMarked(index) ? "   marked" : "")
                + (turns ? "   < > turn" : "");
        g.drawString(about, Theme.MARGIN, height - line - 2, Graphics.TOP | Graphics.LEFT);
    }

    protected void shown() {
        synchronized (this) {
            if (loading) {
                return;
            }
            loading = true;
        }
        // A square, so that it fits whichever way round.
        final int side = Math.min(flow.ui.getWidth(),
                flow.ui.contentHeight() - Theme.SMALL.getHeight() - 4);
        new Thread() {
            public void run() {
                try {
                    Previews.Stored read = Previews.large(picture.url, picture.size, side);
                    synchronized (PictureScreen.this) {
                        stored = read;
                        view = read.turned(picture.turn);
                    }
                } catch (Throwable e) {
                    synchronized (PictureScreen.this) {
                        notice = "No preview";
                    }
                }
                flow.ui.repaint();
            }
        }.start();
    }

    protected synchronized boolean key(int key) {
        answer = null;
        if (key == Keys.SOFT_LEFT || key == Keys.SELECT) {
            if (!gallery.toggle(index)) {
                answer = "No more than " + GalleryScreen.MOST + " at once";
            }
        } else if (key == Keys.LEFT || key == Keys.RIGHT) {
            if (turns) {
                picture.turn = (picture.turn + (key == Keys.RIGHT ? 1 : 3)) & 3;
                if (stored != null) {
                    view = stored.turned(picture.turn);
                }
            } else {
                answer = "Only JPEG pictures can be turned";
            }
        } else {
            return false;
        }
        return true;
    }
}
