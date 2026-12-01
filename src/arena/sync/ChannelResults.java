package arena.sync;

import arena.api.ArenaApi;
import arena.api.Channel;
import arena.api.ChannelPage;
import arena.net.HttpClient;
import java.io.IOException;
import java.util.Hashtable;
import java.util.Vector;

/**
 * A list of channels from the server, fetched a page at a time as far as it is
 * looked at: those found for some words, those a block is in, or those a channel
 * is in.
 */
public final class ChannelResults implements Loader.Source {
    /* A page is asked for when this few channels lie ahead. */
    static final int AHEAD = 9;
    /* After this many pages in a row with nothing of use, no more are asked for. */
    static final int BARREN = 5;

    private static final int SEARCH = 0;
    private static final int OF_BLOCK = 1;
    private static final int OF_CHANNEL = 2;

    private final Uploader.Source tokens;
    private final int kind;
    private final String query;
    private final int scope;
    private final boolean addable;
    /* The block or channel whose channels are listed. */
    private final long id;

    private final Vector channels = new Vector();
    private final Hashtable seen = new Hashtable();
    private int page = 1;
    private boolean more = true;
    private int total = -1;
    private int barren;
    private int reached;
    private Throwable failure;

    /**
     * A search.
     *
     * @param query   words, or empty for every channel, recently changed first
     * @param scope   ArenaApi.NETWORK or ALL
     * @param addable only those the user may add to
     */
    public ChannelResults(Uploader.Source tokens, String query, int scope, boolean addable) {
        this.tokens = tokens;
        this.kind = SEARCH;
        this.query = query;
        this.scope = scope;
        this.addable = addable;
        id = 0;
    }

    private ChannelResults(Uploader.Source tokens, int kind, long id) {
        this.tokens = tokens;
        this.kind = kind;
        this.id = id;
        query = "";
        scope = ArenaApi.ALL;
        addable = false;
    }

    /** The channels a block is in, as far as the user may see them. */
    public static ChannelResults ofBlock(Uploader.Source tokens, long block) {
        return new ChannelResults(tokens, OF_BLOCK, block);
    }

    /** The channels a channel is in. */
    public static ChannelResults ofChannel(Uploader.Source tokens, long channel) {
        return new ChannelResults(tokens, OF_CHANNEL, channel);
    }

    /** Channels found so far. */
    public synchronized int size() {
        return channels.size();
    }

    public synchronized Channel get(int index) {
        return (Channel) channels.elementAt(index);
    }

    /** How many there are in all, as the server says, or -1 before it has. */
    public synchronized int total() {
        return total;
    }

    /** Whether nothing further will be fetched. */
    public synchronized boolean isComplete() {
        return !more || barren >= BARREN;
    }

    /** Why the last page did not arrive, or null. */
    public synchronized Throwable failure() {
        return failure;
    }

    public synchronized void retry() {
        failure = null;
    }

    /** The channel at this index has been looked at. */
    public synchronized void reached(int index) {
        reached = Math.max(reached, index);
    }

    /** Whether next() has something to offer. */
    public synchronized boolean needsMore() {
        return failure == null && !isComplete() && channels.size() - reached <= AHEAD;
    }

    public synchronized Loader.Task next() {
        if (!needsMore()) {
            return null;
        }
        final int wanted = page;
        return new Loader.Task() {
            public String host() {
                return ArenaApi.HOST;
            }

            public void run(HttpClient http) throws Exception {
                String token = tokens.token();
                if (token == null) {
                    throw new IOException("Not set up yet");
                }
                ArenaApi api = new ArenaApi(http, token);
                add(wanted, kind == OF_BLOCK ? api.blockChannels(id, wanted)
                        : kind == OF_CHANNEL ? api.parentChannels(id, wanted)
                        : api.searchChannels(query, scope, addable, wanted));
            }

            public void failed(Throwable why) {
                synchronized (ChannelResults.this) {
                    failure = why;
                }
            }
        };
    }

    private synchronized void add(int number, ChannelPage result) {
        if (number != page) {
            return;
        }
        int before = channels.size();
        for (int i = 0; i < result.channels.size(); i++) {
            Channel channel = (Channel) result.channels.elementAt(i);
            Long key = new Long(channel.id);
            if (seen.put(key, key) == null) {
                channels.addElement(channel);
            }
        }
        barren = channels.size() > before ? 0 : barren + 1;
        page++;
        more = result.hasMore;
        total = result.total;
    }
}
