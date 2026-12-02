package arena.app;

import arena.api.Entry;
import arena.api.PictureAddress;
import arena.sync.AnimationTask;
import arena.sync.ChannelResults;
import arena.sync.Feed;
import arena.sync.Loader;
import arena.sync.PictureTask;
import arena.ui.Keys;
import arena.ui.Screen;
import arena.ui.Text;
import arena.ui.Theme;
import java.util.Vector;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

/**
 * One block as Are.na shows it: its picture or words in a square, and below it
 * two tabs, what else is known about it and the channels it is in.
 *
 * The cursor starts on the square, where left and right lead to the blocks
 * before and after. Further down are the tabs, which left and right change, and
 * the channels, each of which can be opened.
 */
final class EntryScreen extends Screen
        implements Loader.Source, PictureTask.Receiver, AnimationTask.Receiver {
    private static final String[] KINDS = {"Text", "Image", "Link", "File", "Embed", "Block"};
    private static final int SCROLL_BAR = 3;
    private static final int GAP = 4;
    /* Space between the square's edge and words in it. */
    private static final int PADDING = 8;
    /* The side an animation is asked for: small enough to play. */
    private static final int ANIMATION_SIDE = 160;
    /* The most that is fetched of an animation. */
    private static final int ANIMATION = 1536 * 1024;
    /* The tabs. */
    private static final int INFO = 0;
    private static final int CONNECTIONS = 1;
    /* Where the cursor is, besides on the channel with a number from 0. */
    private static final int SQUARE = -2;
    private static final int TABS = -1;

    private final Flow flow;
    private final App app;
    private final Feed feed;
    private final ContentsScreen grid;
    private final Animator animator;
    /* What is fetched from the API: the block's channels, and further blocks. */
    private final Loader.Source pages = new Loader.Source() {
        public Loader.Task next() {
            ChannelResults of = connections();
            Loader.Task task = of == null ? null : of.next();
            return task != null ? task : feed.next();
        }
    };

    private int index;
    private Entry entry;
    private int tab = INFO;
    private int cursor = SQUARE;
    /* The channels the block is in, once their tab has been shown. */
    private ChannelResults connections;
    /* How far the page, and the words in the square, are scrolled. */
    private int scroll;
    private int inner;
    /* The cursor has moved and is to be brought into view. */
    private boolean follow;
    /* As last drawn: the room, the square, and where things are on the page. */
    private int width;
    private int height;
    private int side;
    private int length;
    private int innerLength;
    /* The words in the square and in the first tab. */
    private Vector inside;
    private Vector about;
    /* The still picture, once it is here, or the fact that none is coming. */
    private Image picture;
    private boolean missed;
    /* Whether all that will come of an animation has come. */
    private boolean animated;
    /* Whether another screen is over this one. */
    private boolean covered;
    /* Answer to the last key. */
    private String notice;

    EntryScreen(Flow flow, Feed feed, int index, ContentsScreen grid) {
        this.flow = flow;
        app = flow.app;
        this.feed = feed;
        this.grid = grid;
        this.index = index;
        entry = feed.get(index);
        animator = new Animator(new Runnable() {
            public void run() {
                redrawSquare();
            }
        }, flow.idleLimit());
    }

    public String title() {
        return KINDS[Math.min(entry.kind, KINDS.length - 1)];
    }

    protected String badge() {
        String sending = app.sendBadge();
        return sending != null ? sending
                : (index + 1) + "/" + Math.max(feed.total(), feed.size());
    }

    protected String leftLabel() {
        return "Connect";
    }

    protected void paint(Graphics g, int width, int height) {
        int side = Math.min(width - 2 * Theme.MARGIN, height - 2 * Theme.MARGIN);
        Entry shown;
        Image image;
        boolean failed;
        synchronized (this) {
            this.width = width;
            this.height = height;
            this.side = side;
            shown = entry;
            image = picture;
            failed = missed;
        }
        // Taken together: a key may move to another block while this draws.
        Vector inside;
        Vector about;
        synchronized (this) {
            if (this.inside == null || shown != entry) {
                shown = entry;
                this.inside = inside(shown, side - 2 * PADDING);
                this.about = about(shown, side);
            }
            inside = this.inside;
            about = this.about;
        }
        ChannelResults of = connections();
        int rowHeight = Parts.rowHeight();
        int tabsTop = Theme.MARGIN + side + GAP;
        int body = tabsTop + Parts.tabsHeight() + GAP;
        String status = of == null ? null : status(of);
        int bodyLength = of == null ? Parts.height(about)
                : of.size() * rowHeight + (status != null ? rowHeight : 0);
        innerLength = Parts.height(inside) + 2 * PADDING;
        length = body + bodyLength + Theme.MARGIN;
        if (follow) {
            follow = false;
            if (cursor == SQUARE) {
                scroll = 0;
            } else if (cursor == TABS) {
                scroll = Math.min(Math.max(scroll, tabsTop + Parts.tabsHeight() + 1 - height),
                        tabsTop);
            } else {
                int top = body + cursor * rowHeight;
                scroll = Math.min(Math.max(scroll, top + rowHeight - height), top);
            }
        }
        scroll = clamp(scroll, length - height);
        inner = clamp(inner, innerLength - side);

        int x = (width - side) / 2;
        int y = Theme.MARGIN - scroll;
        paintSquare(g, shown, inside, image, failed, x, y, side);

        String[] labels = {"Info", "Connections"};
        if (of != null && of.total() >= 0) {
            labels[CONNECTIONS] += " " + of.total();
        }
        Parts.tabs(g, labels, of == null ? INFO : CONNECTIONS, cursor == TABS, tabsTop - scroll,
                width);
        y = body - scroll;
        if (of == null) {
            Parts.lines(g, about, x, y, height, false);
        } else {
            for (int i = 0; i < of.size() && y < height; i++, y += rowHeight) {
                if (y + rowHeight > 0) {
                    if (i == cursor) {
                        g.setColor(Theme.HIGHLIGHT);
                        g.fillRect(0, y, width, rowHeight);
                    }
                    Parts.channel(g, of.get(i), y, width, rowHeight);
                }
            }
            if (status != null) {
                g.setFont(Theme.SMALL);
                g.setColor(Theme.MUTED);
                g.drawString(status, x, y + 4, Graphics.TOP | Graphics.LEFT);
            }
        }
        if (length > height) {
            bar(g, width - SCROLL_BAR, 0, height, scroll, length);
        }
        if (notice != null) {
            int line = Theme.SMALL.getHeight() + 4;
            g.setColor(Theme.BACKGROUND);
            g.fillRect(0, height - line, width, line);
            g.setColor(Theme.LINE);
            g.drawLine(0, height - line, width, height - line);
            g.setFont(Theme.SMALL);
            g.setColor(Theme.TEXT);
            Text.draw(g, Text.fit(notice, Theme.SMALL, width - 2 * Theme.MARGIN), Theme.MARGIN,
                    height - line + 3, Graphics.TOP | Graphics.LEFT);
        }
        load();
    }

    private void paintSquare(Graphics g, Entry shown, Vector inside, Image image,
            boolean failed, int x, int y, int side) {
        if (y + side <= 0) {
            return;
        }
        Image moving = animator.frame(shown.picture);
        if (moving != null) {
            image = moving;
        }
        failed |= animator.isBroken(shown.picture);
        if (image != null) {
            g.drawImage(image, x + side / 2, y + side / 2, Graphics.HCENTER | Graphics.VCENTER);
        } else if (shown.picture.length() > 0) {
            if (!failed) {
                g.setColor(Theme.HIGHLIGHT);
                g.fillRect(x, y, side, side);
            }
            g.setFont(Theme.SMALL);
            g.setColor(Theme.MUTED);
            g.drawString(failed ? "No picture. * tries again" : "Loading picture...",
                    x + side / 2, y + (side - Theme.SMALL.getHeight()) / 2,
                    Graphics.TOP | Graphics.HCENTER);
        } else {
            int clipX = g.getClipX();
            int clipY = g.getClipY();
            int clipWidth = g.getClipWidth();
            int clipHeight = g.getClipHeight();
            g.clipRect(x + 1, y + 1, side - 2, side - 2);
            if (shown.kind == Entry.TEXT) {
                Parts.lines(g, inside, x + PADDING, y + PADDING - inner, y + side, false);
                if (innerLength > side) {
                    bar(g, x + side - SCROLL_BAR - 1, y + 1, side - 2, inner, innerLength);
                }
            } else {
                // A few words, in the middle.
                int top = y + Math.max((side - Parts.height(inside)) / 2, PADDING);
                Parts.lines(g, inside, x + side / 2, top, y + side, true);
            }
            g.setClip(clipX, clipY, clipWidth, clipHeight);
        }
        g.setColor(Theme.LINE);
        g.drawRect(x, y, side - 1, side - 1);
    }

    /* A new frame: only the square needs drawing. */
    private void redrawSquare() {
        int top = Theme.MARGIN - scroll;
        if (top + side > 0) {
            ui().repaintContent((width - side) / 2, Math.max(top, 0), side,
                    side + Math.min(top, 0));
        }
    }

    private static void bar(Graphics g, int x, int y, int room, int at, int length) {
        int size = Math.max(room * room / length, 8);
        g.setColor(Theme.MUTED);
        g.fillRect(x, y + (room - size) * at / Math.max(length - room, 1), SCROLL_BAR, size);
    }

    private static Vector inside(Entry entry, int width) {
        Vector lines = new Vector();
        if (entry.kind == Entry.TEXT) {
            Parts.add(lines, entry.text, Theme.MEDIUM, Theme.TEXT, width);
        } else if (entry.kind == Entry.PENDING) {
            Parts.add(lines, "Are.na is still working on this block.", Theme.MEDIUM,
                    Theme.MUTED, width);
        } else if (entry.kind == Entry.ATTACHMENT) {
            Parts.paragraph(lines, ContentsScreen.extension(entry.filename), Theme.BOLD,
                    Theme.TEXT, width);
            Parts.add(lines, entry.filename, Theme.SMALL, Theme.MUTED, width);
        } else {
            Parts.paragraph(lines, entry.title, Theme.BOLD, Theme.TEXT, width);
            Parts.add(lines, entry.source, Theme.SMALL, Theme.MUTED, width);
        }
        return lines;
    }

    private static Vector about(Entry entry, int width) {
        Vector lines = new Vector();
        Parts.paragraph(lines, entry.title, Theme.BOLD, Theme.TEXT, width);
        Parts.paragraph(lines, entry.description, Theme.MEDIUM, Theme.TEXT, width);
        Parts.paragraph(lines, entry.source, Theme.SMALL, Theme.MUTED, width);
        if (entry.filename.length() > 0) {
            String size = entry.fileSize <= 0 ? ""
                    : ", " + (entry.fileSize + 1023) / 1024 + " KB";
            Parts.paragraph(lines, entry.filename + size, Theme.SMALL, Theme.MUTED, width);
        }
        String by = entry.author.length() > 0 ? "by " + entry.author : "";
        if (entry.created > 0) {
            by += (by.length() > 0 ? ", " : "") + GalleryScreen.date(entry.created * 1000);
        }
        Parts.paragraph(lines, by, Theme.SMALL, Theme.MUTED, width);
        return lines;
    }

    /* What stands below the last channel, or null. */
    private static String status(ChannelResults of) {
        if (of.failure() != null) {
            return "* retries. " + App.describe(of.failure());
        }
        if (!of.isComplete()) {
            return of.size() == 0 ? "Loading..." : null;
        }
        return of.size() == 0 ? "In no channels" : null;
    }

    /* The block's channels while their tab is shown, or null. */
    private synchronized ChannelResults connections() {
        if (tab != CONNECTIONS) {
            return null;
        }
        if (connections == null) {
            connections = ChannelResults.ofBlock(app.tokens(), entry.id);
        }
        return connections;
    }

    private static int clamp(int value, int most) {
        return Math.max(Math.min(value, most), 0);
    }

    protected boolean key(int key) {
        notice = null;
        animator.touch();
        int step = 2 * Theme.MEDIUM.getHeight();
        int page = Math.max(height - step, step);
        if (key == Keys.SOFT_RIGHT) {
            app.pages.cancel(pages);
            app.pictures.cancel(this);
            // Not used here, so that the screen is closed.
            return false;
        } else if (key == Keys.SOFT_LEFT) {
            flow.connect(entry, feed.channel());
        } else if (key == '#') {
            if (!flow.connectAsLast(entry)) {
                notice = "Nothing sent before";
            }
        } else if (key == '*') {
            synchronized (this) {
                missed = false;
                animated = false;
                if (connections != null) {
                    connections.retry();
                }
            }
        } else if (key == Keys.UP) {
            up(step);
        } else if (key == Keys.DOWN) {
            down(step);
        } else if (key == Keys.PAGE_UP) {
            cursor = Math.min(cursor, TABS);
            if (scroll > 0) {
                scroll = Math.max(scroll - page, 0);
            } else {
                inner = Math.max(inner - page, 0);
                cursor = SQUARE;
            }
        } else if (key == Keys.PAGE_DOWN) {
            if (scroll == 0 && scrollsInside()) {
                inner = Math.min(inner + page, innerLength - side);
            } else {
                cursor = TABS;
                scroll = clamp(scroll + page, length - height);
            }
        } else if (key == Keys.LEFT || key == Keys.RIGHT) {
            if (cursor == SQUARE) {
                go(key == Keys.LEFT ? -1 : 1);
            } else {
                switchTab();
            }
        } else if (key == Keys.SELECT) {
            if (cursor == TABS) {
                switchTab();
            } else {
                ChannelResults of = connections();
                if (of != null && cursor >= 0 && cursor < of.size()) {
                    flow.browse(of.get(cursor));
                }
            }
        } else {
            return false;
        }
        load();
        return true;
    }

    private synchronized void switchTab() {
        tab = tab == INFO ? CONNECTIONS : INFO;
        cursor = TABS;
        follow = true;
    }

    private boolean scrollsInside() {
        return entry.kind == Entry.TEXT && entry.picture.length() == 0
                && inner < innerLength - side;
    }

    private void up(int step) {
        // How far down the page is with the tabs just in view.
        int rest = Math.max(Theme.MARGIN + side + GAP + Parts.tabsHeight() + 1 - height, 0);
        if (cursor > 0) {
            cursor--;
            follow = true;
        } else if (cursor == 0) {
            cursor = TABS;
            follow = true;
        } else if (cursor == TABS) {
            if (scroll > rest) {
                scroll = Math.max(scroll - step, rest);
            } else {
                cursor = SQUARE;
                follow = true;
            }
        } else {
            inner = Math.max(inner - step, 0);
        }
    }

    private void down(int step) {
        ChannelResults of = connections();
        if (cursor == SQUARE) {
            // The words in the square first.
            if (scroll == 0 && scrollsInside()) {
                inner = Math.min(inner + step, innerLength - side);
            } else {
                cursor = TABS;
                follow = true;
            }
        } else if (of == null) {
            scroll = clamp(scroll + step, length - height);
        } else if (cursor < of.size() - 1) {
            cursor++;
            follow = true;
            of.reached(cursor);
        }
    }

    /* To the next block in this direction, passing over channels. */
    private void go(int direction) {
        int at = index + direction;
        while (at >= 0 && at < feed.size() && feed.get(at).kind == Entry.CHANNEL) {
            at += direction;
        }
        if (at >= 0 && at < feed.size()) {
            app.pages.cancel(pages);
            synchronized (this) {
                index = at;
                entry = feed.get(at);
                connections = null;
                picture = null;
                missed = false;
                animated = false;
                inside = null;
                scroll = 0;
                inner = 0;
            }
            animator.stop();
            app.pages.want(pages);
            grid.select(at);
            feed.reached(at);
            return;
        }
        if (direction > 0 && !feed.isComplete()) {
            feed.reached(feed.size() - 1);
            notice = feed.failure() != null ? App.describe(feed.failure()) : "Loading more...";
            feed.retry();
        } else {
            notice = direction > 0 ? "This is the last one" : "This is the first one";
        }
    }

    protected void shown() {
        synchronized (this) {
            covered = false;
        }
        animator.touch();
        feed.reached(index);
        app.pages.want(pages);
        app.pictures.want(this);
    }

    protected void covered() {
        // Nobody sees it move.
        animator.rest();
    }

    protected synchronized void shed() {
        picture = null;
        missed = false;
        animated = false;
        inside = null;
        about = null;
    }

    protected void left() {
        app.pages.release(pages);
        app.pictures.release(this);
        synchronized (this) {
            // A long download must not hold up the next screen.
            covered = true;
            animated = false;
        }
        animator.stop();
    }

    private void load() {
        ChannelResults of = connections();
        if (feed.needsMore() || (of != null && of.needsMore())) {
            app.pages.kick(pages);
        }
        if (wanted() != null) {
            app.pictures.kick(this);
        }
    }

    /* The address of what is still to be fetched for the block, or null. */
    private synchronized String wanted() {
        String url = entry.picture;
        if (side == 0 || url.length() == 0 || missed) {
            return null;
        }
        boolean here = PictureTask.isAnimation(url) ? animated : picture != null;
        return here ? null : url;
    }

    public Loader.Task next() {
        String url = wanted();
        if (url == null) {
            return null;
        }
        if (PictureTask.isAnimation(url)) {
            return new AnimationTask(url, PictureAddress.animation(url, ANIMATION_SIDE),
                    app.cache, ANIMATION, this);
        }
        return new PictureTask(url, PictureAddress.still(url, side - 2), app.cache, this);
    }

    public void got(String url, byte[] file) {
        int room;
        synchronized (this) {
            room = side - 2;
        }
        Image decoded = null;
        try {
            decoded = flow.decode(file, room, room);
        } catch (Throwable e) {
            // Not a picture the phone can show.
        }
        synchronized (this) {
            // Another block may be on screen by now.
            if (url.equals(entry.picture)) {
                picture = decoded;
                missed = decoded == null;
            }
        }
    }

    public synchronized boolean more(String url, byte[] file, int length, boolean finished) {
        if (covered || !url.equals(entry.picture)) {
            return false;
        }
        animator.feed(url, file, length, finished, side - 2, side - 2);
        animated |= finished;
        return true;
    }

    public synchronized void missed(String url, Throwable why) {
        if (url.equals(entry.picture)) {
            // What has arrived of an animation goes on playing.
            animated = true;
            missed = animator.frame(url) == null;
        }
    }
}
