package arena.sync;

import arena.api.ArenaApi;
import arena.api.Entry;
import arena.api.EntryPage;
import arena.net.HttpClient;
import java.io.IOException;
import java.util.Hashtable;
import java.util.Vector;

/**
 * A channel's contents or the results of a search, fetched a page at a time as
 * far as they are looked at.
 *
 * A channel seen before is shown from the cache at once. Then its first page is
 * asked for again: if nothing there has changed, the further pages are taken
 * from the cache too, and otherwise everything is fetched anew. Without a
 * connection the cached pages stay.
 */
public final class Feed implements Loader.Source {
    /* A page is asked for when this few entries lie ahead. */
    static final int AHEAD = 9;
    /* A page fetched this lately is not asked for again. */
    static final long FRESH = 30000;

    private final Uploader.Source tokens;
    private final long channel;
    private final String query;
    private final int scope;
    private final boolean newest;
    /* Null for a search, which is not cached. */
    private final Cache cache;

    /* Entry objects, in the server's order, and their ids. */
    private Vector entries = new Vector();
    private Hashtable seen = new Hashtable();
    /* The page to ask for next, counted from 1. */
    private int page = 1;
    private boolean more = true;
    private int total = -1;
    /* The furthest entry looked at. */
    private int reached;
    private Throwable failure;

    /* The first page as it came from the cache, until it has been checked. */
    private byte[] unchecked;
    /* Whether further pages may come from the cache. */
    private boolean trusted;
    /* Checking failed: what is shown may be out of date. */
    private boolean stale;
    /* Counts fresh starts, so that late pages of an earlier one are dropped. */
    private int generation;

    private Feed(Uploader.Source tokens, long channel, String query, int scope, boolean newest,
            Cache cache) {
        this.tokens = tokens;
        this.channel = channel;
        this.query = query;
        this.scope = scope;
        this.newest = newest;
        this.cache = cache;
    }

    /** @param cache may be null */
    public static Feed ofChannel(Uploader.Source tokens, long channel, Cache cache) {
        return new Feed(tokens, channel, null, ArenaApi.MINE, false, cache);
    }

    /**
     * Blocks that match; newest first, or the best match first.
     *
     * @param scope ArenaApi.MINE, NETWORK or ALL
     */
    public static Feed search(Uploader.Source tokens, String query, int scope, boolean newest) {
        return new Feed(tokens, 0, query, scope, newest, null);
    }

    /** The same search sorted the other way. */
    public Feed resorted() {
        return search(tokens, query, scope, !newest);
    }

    /** Where cached pages of a channel are kept. */
    public static String key(long channel) {
        return "feed:" + channel + ":";
    }

    /** The channel listed, or 0 for a search. */
    public long channel() {
        return channel;
    }

    /** What was searched for, or null for a channel. */
    public String query() {
        return query;
    }

    public boolean isNewestFirst() {
        return newest;
    }

    /** Entries fetched so far. */
    public synchronized int size() {
        return entries.size();
    }

    /**
     * The entry at this place. A fresh start can shorten the list at any time,
     * so a place past the end gives an empty entry.
     */
    public synchronized Entry get(int index) {
        if (index >= 0 && index < entries.size()) {
            return (Entry) entries.elementAt(index);
        }
        Entry gone = new Entry();
        gone.kind = Entry.PENDING;
        return gone;
    }

    /** How many there are in all, as the server says, or -1 before it has. */
    public synchronized int total() {
        return total;
    }

    /** Whether there is nothing further to fetch. */
    public synchronized boolean isComplete() {
        return !more;
    }

    /** Whether this is an old copy that could not be checked. */
    public synchronized boolean isStale() {
        return stale;
    }

    /** Why the last page did not arrive, or null. */
    public synchronized Throwable failure() {
        return failure;
    }

    /** Asks again for a page that did not arrive. */
    public synchronized void retry() {
        failure = null;
    }

    /** Starts over, from the server. */
    public synchronized void reload() {
        if (cache != null) {
            cache.removeAll(key(channel));
        }
        clear();
        unchecked = null;
        trusted = false;
        stale = false;
        failure = null;
        reached = 0;
    }

    /** The entry at this index has been looked at. */
    public synchronized void reached(int index) {
        reached = Math.max(reached, index);
    }

    /** Whether next() has something to offer. */
    public synchronized boolean needsMore() {
        return unchecked != null
                || (failure == null && more && entries.size() - reached <= AHEAD);
    }

    public synchronized Loader.Task next() {
        if (!needsMore()) {
            return null;
        }
        final int wanted = unchecked != null ? 1 : page;
        final int start = generation;
        final byte[] old = unchecked;
        return new Loader.Task() {
            public String host() {
                return ArenaApi.HOST;
            }

            public void run(HttpClient http) throws Exception {
                if (old != null) {
                    check(start, old, fetch(http, 1));
                } else if (!fromCache(start, wanted)) {
                    keep(start, wanted, fetch(http, wanted));
                }
            }

            public void failed(Throwable why) {
                synchronized (Feed.this) {
                    if (start != generation) {
                        return;
                    }
                    if (old != null) {
                        // What there is will have to do.
                        unchecked = null;
                        trusted = true;
                        stale = true;
                    } else {
                        failure = why;
                    }
                }
            }
        };
    }

    private EntryPage fetch(HttpClient http, int number) throws IOException {
        String token = tokens.token();
        if (token == null) {
            throw new IOException("Not set up yet");
        }
        ArenaApi api = new ArenaApi(http, token);
        return query == null ? api.contents(channel, number)
                : api.searchBlocks(query, scope, newest, number);
    }

    /* Takes the page from the cache, if that will do. */
    private synchronized boolean fromCache(int start, int number) {
        if (cache == null || (number > 1 && !trusted)) {
            return false;
        }
        byte[] stored = cache.get(key(channel) + number);
        EntryPage result = stored == null ? null : EntryPage.decode(stored);
        if (result == null) {
            return false;
        }
        if (start == generation && number == page) {
            if (number == 1) {
                long age = System.currentTimeMillis() - result.fetched;
                if (age >= 0 && age < FRESH) {
                    trusted = true;
                } else {
                    unchecked = stored;
                }
            }
            add(result);
        }
        return true;
    }

    /* A page from the server. */
    private synchronized void keep(int start, int number, EntryPage result) throws IOException {
        if (start != generation || number != page) {
            return;
        }
        store(number, result);
        add(result);
    }

    /* The first page again, to compare with the copy being shown. */
    private synchronized void check(int start, byte[] old, EntryPage result) throws IOException {
        if (start != generation) {
            return;
        }
        unchecked = null;
        EntryPage shown = EntryPage.decode(old);
        if (shown != null && result.sameAs(shown)) {
            trusted = true;
            // Stored again for its new date.
            store(1, result);
        } else {
            cache.removeAll(key(channel));
            clear();
            trusted = false;
            store(1, result);
            add(result);
        }
    }

    private void store(int number, EntryPage result) throws IOException {
        if (cache != null) {
            result.fetched = System.currentTimeMillis();
            cache.put(key(channel) + number, result.encode());
        }
    }

    private void clear() {
        // New objects: a screen may be looking at the old ones.
        entries = new Vector();
        seen = new Hashtable();
        page = 1;
        more = true;
        total = -1;
        generation++;
    }

    private void add(EntryPage result) {
        for (int i = 0; i < result.entries.size(); i++) {
            Entry entry = (Entry) result.entries.elementAt(i);
            // Something added in the meantime moves the rest along, so that one
            // can come twice. Blocks and channels are numbered apart.
            Long id = new Long(entry.kind == Entry.CHANNEL ? -entry.id : entry.id);
            if (seen.put(id, id) == null) {
                entries.addElement(entry);
            }
        }
        page++;
        total = result.total;
        more = result.hasMore && result.entries.size() > 0;
    }
}
