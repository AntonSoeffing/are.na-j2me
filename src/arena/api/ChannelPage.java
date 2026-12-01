package arena.api;

import java.util.Vector;

/** One page of a channel listing. */
public final class ChannelPage {
    /** Channel objects, in the server's order. */
    public final Vector channels = new Vector();
    public boolean hasMore;
    /** Channels in all pages together. */
    public int total = -1;
    /** The channel with the mark searched for, if it is on this page. */
    Channel marked;
}
