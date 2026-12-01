package arena.api;

/** What the app keeps about one channel. */
public final class Channel {
    /** Anyone may see and add to it. */
    public static final int OPEN = 0;
    /** Anyone may see it; only collaborators add to it. */
    public static final int CLOSED = 1;
    public static final int PRIVATE = 2;

    public final long id;
    public final String title;
    public final String slug;
    public final int visibility;
    /** Number of blocks and channels in it. */
    public final int contents;
    /** Seconds since 1970, or 0 if unknown. */
    public final long updated;
    /**
     * Found by a search, not listed among the user's own. Such a channel is kept
     * in the stored list while it counts as recently used.
     */
    public final boolean found;

    public Channel(long id, String title, String slug, int visibility, int contents,
            long updated) {
        this(id, title, slug, visibility, contents, updated, false);
    }

    private Channel(long id, String title, String slug, int visibility, int contents,
            long updated, boolean found) {
        this.id = id;
        this.title = title;
        this.slug = slug;
        this.visibility = visibility;
        this.contents = contents;
        this.updated = updated;
        this.found = found;
    }

    /** This channel as one found by a search. */
    public Channel asFound() {
        return new Channel(id, title, slug, visibility, contents, updated, true);
    }
}
