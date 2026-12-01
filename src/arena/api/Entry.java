package arena.api;

/**
 * One thing listed in a channel or found by a search: a block, or another
 * channel. Only what the app shows is kept; absent text is empty.
 */
public final class Entry {
    public static final int TEXT = 0;
    public static final int IMAGE = 1;
    public static final int LINK = 2;
    /** A file, such as a recording or a PDF. */
    public static final int ATTACHMENT = 3;
    public static final int EMBED = 4;
    /** A block Are.na is still working on. */
    public static final int PENDING = 5;
    public static final int CHANNEL = 6;

    public long id;
    public int kind;
    public String title = "";
    /** The words of a text block, without their markup. */
    public String text = "";
    public String description = "";
    /** The address a link or embed came from. */
    public String source = "";
    /** The address of a small version of its picture, if it has one. */
    public String picture = "";
    /** The name of an attached file. */
    public String filename = "";
    /** The length of an attached file in bytes, or 0. */
    public long fileSize;
    /** Who added it, or who owns the channel. */
    public String author = "";
    /** Seconds since 1970, or 0 if unknown. */
    public long created;
    /** Set for a channel only. */
    public Channel channel;
    /**
     * The id of its connection to the channel it was listed in, or 0 if it was
     * not listed in one.
     */
    public long connection;

    /** A few words to know it by; may be empty. */
    public String label() {
        if (title.length() > 0) {
            return title;
        }
        if (text.length() > 0) {
            return (text.length() <= 80 ? text : text.substring(0, 80)).replace('\n', ' ');
        }
        return filename.length() > 0 ? filename : source;
    }
}
