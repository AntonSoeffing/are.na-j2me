package arena.app;

import arena.files.Gallery;
import arena.files.Picture;
import arena.ui.Keys;
import arena.ui.Screen;
import arena.ui.Text;
import arena.ui.Theme;
import java.util.Calendar;
import java.util.Date;
import java.util.Hashtable;
import java.util.Vector;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

/**
 * The pictures and videos on the phone as a grid, newest first. The centre key marks them;
 * the marked ones, or else the one under the cursor, go to the channels chosen
 * next. The list is made anew for each visit.
 */
final class GalleryScreen extends Screen {
    /** The most that can be sent in one go. */
    static final int MOST = 20;

    private static final int COLUMNS = 3;
    /* The width of the frame around the picture under the cursor. */
    private static final int FRAME = 3;
    private static final int SCROLL_BAR = 3;
    /* The room at each side of the grid; the scroll bar is in the right one. */
    private static final int SIDE_MARGIN = SCROLL_BAR + 1;
    private static final int BOX = 13;
    /* Small views kept: more than the two pages that are wanted at a time. */
    private static final int KEPT = 48;
    /* Stands for a file no view could be made of. */
    private static final Object NONE = new Object();

    private final Flow flow;
    /* Null until a search has run to its end. */
    private volatile Picture[] pictures;
    private boolean[] marked;
    private int markedCount;
    private int selected;
    /* The top row on screen, and how many rows fitted when last drawn. */
    private int first;
    private int rows = 1;
    private int viewWidth;
    private int viewHeight;

    private boolean searching;
    private boolean loading;
    private volatile boolean gone;
    private volatile int found;
    private volatile String problem;
    /* Answer to the last key, shown instead of the footer. */
    private String notice;
    /* Views by key(), and the keys in the order they were made. */
    private final Hashtable views = new Hashtable();
    private final Vector order = new Vector();

    GalleryScreen(Flow flow) {
        this.flow = flow;
    }

    public String title() {
        return markedCount > 0 ? markedCount + " selected" : "Gallery";
    }

    protected String badge() {
        String sending = flow.app.sendBadge();
        Picture[] all = pictures;
        return sending != null ? sending : all != null ? String.valueOf(all.length) : null;
    }

    protected String leftLabel() {
        Picture[] all = pictures;
        return all != null && all.length > 0 ? "Channels" : null;
    }

    protected void paint(Graphics g, int width, int height) {
        Picture[] all = pictures;
        if (all == null || all.length == 0) {
            g.setFont(Theme.MEDIUM);
            g.setColor(Theme.MUTED);
            String text = problem != null ? problem : all != null ? "No pictures or videos."
                    : "Looking for files... " + (found > 0 ? String.valueOf(found) : "");
            Text.paragraph(g, text, Theme.MARGIN, Theme.MARGIN, width - 2 * Theme.MARGIN);
            return;
        }
        height -= Theme.SMALL.getHeight() + 4;
        g.setColor(Theme.LINE);
        g.drawLine(0, height, width, height);
        g.setFont(Theme.SMALL);
        g.setColor(Theme.MUTED);
        Text.draw(g, Text.fit(footer(all[selected]), Theme.SMALL, width - 2 * Theme.MARGIN),
                Theme.MARGIN, height + 3, Graphics.TOP | Graphics.LEFT);

        int cell = (width - 2 * SIDE_MARGIN) / COLUMNS;
        // The same room on both sides.
        if ((width - cell * COLUMNS) % 2 != 0) {
            cell--;
        }
        int edge = (width - cell * COLUMNS) / 2;
        // Room for a picture of the camera's shape, 4 by 3.
        int cellHeight = (cell - 2 * FRAME) * 3 / 4 + 2 * FRAME;
        int total = (all.length + COLUMNS - 1) / COLUMNS;
        synchronized (this) {
            rows = Math.max(height / cellHeight, 1);
            viewWidth = cell - 2 * FRAME;
            viewHeight = cellHeight - 2 * FRAME;
            int row = selected / COLUMNS;
            if (row < first) {
                first = row;
            } else if (row >= first + rows) {
                first = row - rows + 1;
            }
            first = Math.max(Math.min(first, total - rows), 0);
        }
        for (int i = first * COLUMNS; i < all.length && i < (first + rows) * COLUMNS; i++) {
            paintCell(g, all[i], i, edge + (i % COLUMNS) * cell,
                    (i / COLUMNS - first) * cellHeight, cell, cellHeight);
        }
        if (total > rows) {
            int whole = rows * cellHeight;
            int size = Math.max(whole * rows / total, 8);
            int top = (whole - size) * first / (total - rows);
            g.setColor(Theme.MUTED);
            g.fillRect(width - SCROLL_BAR, top, SCROLL_BAR, size);
        }
        load();
    }

    private void paintCell(Graphics g, Picture picture, int index, int x, int y, int width,
            int height) {
        if (index == selected) {
            g.setColor(Theme.TEXT);
            g.fillRect(x, y, width, height);
        }
        int inner = width - 2 * FRAME;
        int innerHeight = height - 2 * FRAME;
        Object view = views.get(key(picture));
        g.setColor(Theme.HIGHLIGHT);
        g.fillRect(x + FRAME, y + FRAME, inner, innerHeight);
        if (view instanceof Image) {
            g.drawImage((Image) view, x + width / 2, y + height / 2,
                    Graphics.HCENTER | Graphics.VCENTER);
        } else if (picture.video) {
            paintVideo(g, picture, x + width / 2, y + FRAME, innerHeight);
        } else if (view == NONE) {
            // The name is all there is to tell it by.
            g.setFont(Theme.SMALL);
            g.setColor(Theme.MUTED);
            Text.draw(g, Text.fit(picture.name, Theme.SMALL, inner - 2), x + width / 2,
                    y + (height - Theme.SMALL.getHeight()) / 2,
                    Graphics.TOP | Graphics.HCENTER);
        }
        if (marked[index]) {
            int left = x + width - FRAME - BOX - 1;
            int top = y + height - FRAME - BOX - 1;
            g.setColor(Theme.BACKGROUND);
            g.fillRect(left, top, BOX, BOX);
            g.setColor(Theme.TEXT);
            g.drawRect(left, top, BOX - 1, BOX - 1);
            g.fillRect(left + 3, top + 3, BOX - 6, BOX - 6);
        }
    }

    /* No frame of a video can be had: a play sign and its size stand for it. */
    private void paintVideo(Graphics g, Picture video, int middle, int top, int height) {
        int line = Theme.SMALL.getHeight();
        int sign = Math.max(Math.min(height - line - 6, 18), 6);
        int y = top + (height - sign - line - 2) / 2;
        g.setColor(Theme.MUTED);
        g.fillTriangle(middle - sign / 3, y, middle - sign / 3, y + sign,
                middle + sign / 2, y + sign / 2);
        g.setFont(Theme.SMALL);
        g.drawString(size(video.size), middle, y + sign + 2, Graphics.TOP | Graphics.HCENTER);
    }

    /* A file's size, in MB once KB would be a long number. */
    static String size(int bytes) {
        if (bytes < 1000 * 1024) {
            return bytes / 1024 + " KB";
        }
        int tenths = (int) (bytes * 10L / (1024 * 1024));
        return tenths / 10 + "." + tenths % 10 + " MB";
    }

    private String footer(Picture current) {
        if (notice != null) {
            return notice;
        }
        if (markedCount == 0) {
            return date(current.modified) + "   " + size(current.size)
                    + (current.video ? "   video" : "   * view");
        }
        int last = flow.lastChannels().length;
        return (last > 0 ? "# same as last (" + last + ")   " : "") + "C unmarks all";
    }

    protected boolean key(int key) {
        notice = null;
        Picture[] all = pictures;
        if (all == null || all.length == 0) {
            return false;
        }
        int count = all.length;
        int page = rows * COLUMNS;
        if (key == Keys.LEFT) {
            selected = (selected + count - 1) % count;
        } else if (key == Keys.RIGHT) {
            selected = (selected + 1) % count;
        } else if (key == Keys.UP) {
            if (selected >= COLUMNS) {
                selected -= COLUMNS;
            } else {
                // To the bottom of the same column.
                int bottom = (count - 1) / COLUMNS * COLUMNS + selected;
                selected = bottom < count ? bottom : Math.max(bottom - COLUMNS, 0);
            }
        } else if (key == Keys.DOWN) {
            if (selected + COLUMNS < count) {
                selected += COLUMNS;
            } else if (selected / COLUMNS < (count - 1) / COLUMNS) {
                selected = count - 1;
            } else {
                selected %= COLUMNS;
            }
        } else if (key == Keys.PAGE_UP) {
            selected = Math.max(selected - page, 0);
        } else if (key == Keys.PAGE_DOWN) {
            selected = Math.min(selected + page, count - 1);
        } else if (key == Keys.SELECT) {
            toggle(selected);
        } else if (key == Keys.CLEAR) {
            for (int i = 0; i < count; i++) {
                marked[i] = false;
            }
            markedCount = 0;
        } else if (key == Keys.SOFT_LEFT) {
            flow.choosePictures(chosen());
        } else if (key == '#') {
            if (!flow.sendPicturesAsLast(chosen())) {
                notice = "Nothing sent before";
            }
        } else if (key == '*') {
            if (all[selected].video) {
                notice = "No preview of videos";
            } else {
                ui().push(new PictureScreen(flow, this, selected, all[selected]));
            }
        } else {
            return false;
        }
        return true;
    }

    boolean isMarked(int index) {
        return marked[index];
    }

    /** @return false if no more can be marked */
    boolean toggle(int index) {
        if (!marked[index] && markedCount >= MOST) {
            notice = "No more than " + MOST + " at once";
            return false;
        }
        marked[index] = !marked[index];
        markedCount += marked[index] ? 1 : -1;
        return true;
    }

    /* The marked pictures, or the one under the cursor; the oldest first. */
    private Picture[] chosen() {
        Picture[] all = pictures;
        if (markedCount == 0) {
            return new Picture[] {all[selected]};
        }
        Picture[] chosen = new Picture[markedCount];
        int n = 0;
        for (int i = all.length - 1; i >= 0; i--) {
            if (marked[i]) {
                chosen[n++] = all[i];
            }
        }
        return chosen;
    }

    protected void shown() {
        synchronized (this) {
            gone = false;
            if (searching || pictures != null) {
                return;
            }
            searching = true;
            problem = null;
        }
        new Thread() {
            public void run() {
                search();
            }
        }.start();
    }

    private void search() {
        Picture[] result = null;
        final boolean[] givenUp = new boolean[1];
        try {
            result = flow.gallery.pictures(new Gallery.Progress() {
                public boolean found(int count) {
                    found = count;
                    if (count % 10 == 0) {
                        flow.ui.repaint();
                    }
                    givenUp[0] = gone;
                    return !givenUp[0];
                }
            });
        } catch (SecurityException e) {
            problem = "Reading files was not allowed";
        } catch (OutOfMemoryError e) {
            problem = "Not enough memory to list the files";
        } catch (Throwable e) {
            problem = "No list: " + e.getMessage();
        }
        boolean again;
        synchronized (this) {
            // What was found before giving up is not the whole list.
            if (!givenUp[0] && result != null) {
                marked = new boolean[result.length];
                pictures = result;
            }
            searching = false;
            // Back on screen before the search had stopped.
            again = givenUp[0] && !gone;
        }
        if (again) {
            shown();
        }
        flow.ui.repaint();
    }

    protected void left() {
        gone = true;
    }

    protected synchronized void shed() {
        views.clear();
        order.removeAllElements();
    }

    /* Makes the views that are missing, on a thread that ends when none are. */
    private void load() {
        synchronized (this) {
            if (loading || gone || wanted() == null) {
                return;
            }
            loading = true;
        }
        new Thread() {
            public void run() {
                while (true) {
                    Picture picture;
                    String key;
                    int turn;
                    int width;
                    int height;
                    synchronized (GalleryScreen.this) {
                        picture = gone ? null : wanted();
                        if (picture == null) {
                            loading = false;
                            return;
                        }
                        key = key(picture);
                        turn = picture.turn;
                        width = viewWidth;
                        height = viewHeight;
                    }
                    Object view = NONE;
                    try {
                        try {
                            view = Previews.small(picture.url, picture.size, width, height, turn);
                        } catch (OutOfMemoryError e) {
                            flow.makeRoom();
                            view = Previews.small(picture.url, picture.size, width, height, turn);
                        }
                    } catch (Throwable e) {
                        // Unreadable or too large; it can still be sent.
                    }
                    keep(key, view);
                    flow.ui.repaint();
                }
            }
        }.start();
    }

    /* The next picture on this page or the one after it that has no view yet; videos get none. */
    private synchronized Picture wanted() {
        Picture[] all = pictures;
        if (all == null) {
            return null;
        }
        int end = Math.min(all.length, (first + 2 * rows) * COLUMNS);
        for (int i = first * COLUMNS; i < end; i++) {
            if (!all[i].video && !views.containsKey(key(all[i]))) {
                return all[i];
            }
        }
        return null;
    }

    /* A turned picture needs another view. */
    private static String key(Picture picture) {
        return picture.turn + picture.url;
    }

    private synchronized void keep(String key, Object view) {
        views.put(key, view);
        order.addElement(key);
        if (order.size() <= KEPT) {
            return;
        }
        // The oldest that is not wanted now makes room.
        Picture[] all = pictures;
        int end = Math.min(all.length, (first + 2 * rows) * COLUMNS);
        for (int i = 0; i < order.size(); i++) {
            String old = (String) order.elementAt(i);
            boolean needed = false;
            for (int j = first * COLUMNS; j < end && !needed; j++) {
                needed = key(all[j]).equals(old);
            }
            if (!needed) {
                views.remove(old);
                order.removeElementAt(i);
                return;
            }
        }
    }

    /* Day and month, and the time; the year only if it is not this one. */
    static String date(long time) {
        Calendar when = Calendar.getInstance();
        when.setTime(new Date());
        int year = when.get(Calendar.YEAR);
        when.setTime(new Date(time));
        int minute = when.get(Calendar.MINUTE);
        String day = when.get(Calendar.DAY_OF_MONTH) + "." + (when.get(Calendar.MONTH) + 1) + ".";
        return when.get(Calendar.YEAR) != year ? day + when.get(Calendar.YEAR)
                : day + " " + when.get(Calendar.HOUR_OF_DAY) + ":"
                        + (minute < 10 ? "0" : "") + minute;
    }
}
