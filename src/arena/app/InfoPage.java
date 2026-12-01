package arena.app;

import arena.api.Channel;
import arena.api.ChannelInfo;
import arena.sync.ChannelDetails;
import arena.sync.ChannelResults;
import arena.sync.Loader;
import arena.ui.Theme;
import java.util.Calendar;
import java.util.Date;
import java.util.Vector;
import javax.microedition.lcdui.Graphics;

/**
 * What there is to know about a channel, as the head of its page says on Are.na,
 * and below it the channels it is in. Up and down scroll, and then go through
 * those channels.
 */
final class InfoPage implements Loader.Source {
    private static final int SCROLL_BAR = 3;

    private final ChannelDetails details;
    private final ChannelResults parents;

    private int scroll;
    /* The channel under the cursor, or -1 while reading. */
    private int row = -1;
    /* The words above the channels, and what they were made from. */
    private Vector lines;
    private ChannelInfo source;
    private int followers;
    private int parentCount;
    /* As last drawn: where the channels begin, and the room and length. */
    private int rowsTop;
    private int height;
    private int length;
    /* The cursor has moved and is to be brought into view. */
    private boolean follow;

    InfoPage(App app, long channel) {
        details = new ChannelDetails(app.tokens(), channel, app.cache);
        parents = ChannelResults.ofChannel(app.tokens(), channel);
    }

    public Loader.Task next() {
        Loader.Task task = details.next();
        return task != null ? task : parents.next();
    }

    boolean needsMore() {
        return details.needsMore() || parents.needsMore();
    }

    void retry() {
        details.retry();
        parents.retry();
    }

    /** @return false if there is nothing above, so the cursor leaves the page */
    boolean up() {
        if (row > 0) {
            row--;
            follow = true;
        } else if (row == 0) {
            row = -1;
        } else if (scroll > 0) {
            scroll = Math.max(scroll - step(), 0);
        } else {
            return false;
        }
        return true;
    }

    void down() {
        if (row >= 0) {
            if (row < parents.size() - 1) {
                row++;
                follow = true;
                parents.reached(row);
            }
        } else if (parents.size() > 0 && rowsTop + Parts.rowHeight() - scroll <= height) {
            row = 0;
            follow = true;
        } else {
            scroll = Math.max(Math.min(scroll + step(), length - height), 0);
        }
    }

    void page(int direction) {
        row = -1;
        scroll = Math.max(Math.min(scroll + direction * (height - step()), length - height), 0);
    }

    /** The channel under the cursor, or null. */
    Channel selected() {
        return row >= 0 && row < parents.size() ? parents.get(row) : null;
    }

    /** @param visible whether the cursor is on the page just now */
    void paint(Graphics g, int width, int height, boolean visible) {
        this.height = height;
        int text = width - 2 * Theme.MARGIN;
        words(text);
        rowsTop = Theme.MARGIN + Parts.height(lines);
        int rowHeight = Parts.rowHeight();
        String status = status();
        length = rowsTop + parents.size() * rowHeight
                + (status != null ? rowHeight : 0) + Theme.MARGIN;
        if (follow && row >= 0) {
            int top = rowsTop + row * rowHeight;
            scroll = Math.min(Math.max(scroll, top + rowHeight - height), top);
            follow = false;
        }
        scroll = Math.max(Math.min(scroll, length - height), 0);
        Parts.lines(g, lines, Theme.MARGIN, Theme.MARGIN - scroll, height, false);
        int y = rowsTop - scroll;
        for (int i = 0; i < parents.size() && y < height; i++, y += rowHeight) {
            if (y + rowHeight > 0) {
                if (i == row && visible) {
                    g.setColor(Theme.HIGHLIGHT);
                    g.fillRect(0, y, width, rowHeight);
                }
                Parts.channel(g, parents.get(i), y, width, rowHeight);
            }
        }
        if (status != null && y < height) {
            g.setFont(Theme.SMALL);
            g.setColor(Theme.MUTED);
            g.drawString(status, Theme.MARGIN, y + 4, Graphics.TOP | Graphics.LEFT);
        }
        if (length > height) {
            int bar = Math.max(height * height / length, 8);
            g.setColor(Theme.MUTED);
            g.fillRect(width - SCROLL_BAR, (height - bar) * scroll / (length - height),
                    SCROLL_BAR, bar);
        }
    }

    private static int step() {
        return 2 * Theme.MEDIUM.getHeight();
    }

    /* What stands below the last channel, or null. */
    private String status() {
        if (parents.failure() != null) {
            return "* retries. " + App.describe(parents.failure());
        }
        if (!parents.isComplete()) {
            return parents.size() == 0 ? "Loading..." : null;
        }
        return parents.size() == 0 ? "In no channels yet" : null;
    }

    private void words(int width) {
        ChannelInfo info = details.info();
        int known = info == null ? -1 : info.followers;
        if (lines != null && info == source && known == followers
                && parents.total() == parentCount) {
            return;
        }
        source = info;
        followers = known;
        parentCount = parents.total();
        Vector all = new Vector();
        if (info == null) {
            Throwable failure = details.failure();
            Parts.paragraph(all, failure != null ? "* retries. " + App.describe(failure)
                    : "Loading...", Theme.MEDIUM, Theme.MUTED, width);
        } else {
            int color = info.visibility == Channel.OPEN ? Theme.OPEN
                    : info.visibility == Channel.PRIVATE ? Theme.PRIVATE : Theme.TEXT;
            Parts.paragraph(all, info.title, Theme.BOLD, color, width);
            String by = "by " + info.owner;
            if (info.collaborators > 0) {
                by += " and " + info.collaborators
                        + (info.collaborators == 1 ? " collaborator" : " collaborators");
            }
            Parts.paragraph(all, by, Theme.MEDIUM, Theme.TEXT, width);
            Parts.paragraph(all, info.description, Theme.MEDIUM, Theme.TEXT, width);
            String contents = info.blocks + (info.blocks == 1 ? " block" : " blocks");
            if (info.channels > 0) {
                contents += ", " + info.channels
                        + (info.channels == 1 ? " channel" : " channels");
            }
            fact(all, "Length: " + contents, width);
            fact(all, "Followers: " + (known < 0 ? "..." : String.valueOf(known)), width);
            fact(all, "Started: " + day(info.created), width);
            fact(all, "Modified: " + day(info.updated), width);
            fact(all, info.visibility == Channel.OPEN ? "Open: anyone can add to it"
                    : info.visibility == Channel.PRIVATE ? "Private" : "Closed", width);
            Throwable failure = details.failure();
            if (failure != null) {
                fact(all, "Not up to date. " + App.describe(failure), width);
            }
        }
        Parts.paragraph(all, "", Theme.SMALL, Theme.MUTED, width);
        Parts.add(all, parentCount > 0 ? "Appears in " + parentCount : "Appears in",
                Theme.BOLD, Theme.TEXT, width);
        lines = all;
    }

    private static void fact(Vector lines, String text, int width) {
        Parts.add(lines, text, Theme.SMALL, Theme.MUTED, width);
    }

    private static String day(long seconds) {
        if (seconds <= 0) {
            return "unknown";
        }
        Calendar when = Calendar.getInstance();
        when.setTime(new Date(seconds * 1000));
        return when.get(Calendar.DAY_OF_MONTH) + "." + (when.get(Calendar.MONTH) + 1) + "."
                + when.get(Calendar.YEAR);
    }
}
