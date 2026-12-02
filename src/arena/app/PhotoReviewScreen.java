package arena.app;

import arena.store.Item;
import arena.ui.Theme;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

/** A photo from the camera, or a picture file from the gallery. */
final class PhotoReviewScreen extends ReviewScreen {
    private boolean loading;
    private volatile Image preview;
    private volatile String notice;

    PhotoReviewScreen(Flow flow, Item item, int origin) {
        super(flow, item, origin);
    }

    public String title() {
        return item.kind == Item.FILE ? "Picture" : "Photo";
    }

    protected String againLabel() {
        return "Retake";
    }

    protected void again() {
        flow.retake(this, item);
    }

    protected void paintContent(Graphics g, int width, int height) {
        Image picture = preview;
        if (picture != null) {
            g.drawImage(picture, width / 2, height / 2, Graphics.HCENTER | Graphics.VCENTER);
        } else {
            g.setColor(Theme.MUTED);
            g.drawString(notice != null ? notice : "Loading...", width / 2, height / 2,
                    Graphics.TOP | Graphics.HCENTER);
        }
    }

    protected synchronized void shed() {
        preview = null;
        loading = false;
    }

    protected void shown() {
        synchronized (this) {
            if (loading) {
                return;
            }
            loading = true;
        }
        final int width = flow.ui.getWidth();
        final int height = room(flow.ui.contentHeight());
        // Reading and decoding a picture takes a while.
        new Thread() {
            public void run() {
                try {
                    if (item.kind == Item.FILE) {
                        preview = Previews.large(item.file, item.size, Math.min(width, height))
                                .turned(item.turn);
                    } else {
                        preview = flow.decode(flow.app.outbox.media(item), width, height);
                    }
                } catch (Throwable e) {
                    // The picture may be too large to decode; it can still be sent.
                    notice = "No preview";
                }
                flow.ui.repaint();
            }
        }.start();
    }
}
