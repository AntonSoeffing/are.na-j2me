package arena.sync;

import arena.api.ArenaApi;
import arena.api.Channel;
import arena.api.ChannelPage;
import arena.net.HttpClient;
import java.io.IOException;
import java.util.Vector;

/** The channels the user has connected one block to, all of them. */
public final class Connections implements Loader.Source {
    /* Pages of 100; a block in more channels than this is rare indeed. */
    private static final int MAX_PAGES = 5;

    private final Uploader.Source tokens;
    private final long block;
    private final Vector channels = new Vector();
    private int page = 1;
    private boolean complete;
    private Throwable failure;

    public Connections(Uploader.Source tokens, long block) {
        this.tokens = tokens;
        this.block = block;
    }

    /** Whether all have arrived. */
    public synchronized boolean isComplete() {
        return complete;
    }

    /** Why they have not, or null. */
    public synchronized Throwable failure() {
        return failure;
    }

    public synchronized void retry() {
        failure = null;
    }

    /** The channels, once complete; empty before. */
    public synchronized Channel[] channels() {
        Channel[] all = new Channel[complete ? channels.size() : 0];
        for (int i = 0; i < all.length; i++) {
            all[i] = (Channel) channels.elementAt(i);
        }
        return all;
    }

    /** Whether next() has something to offer. */
    public synchronized boolean needsMore() {
        return !complete && failure == null;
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
                add(wanted, new ArenaApi(http, token).connections(block, wanted));
            }

            public void failed(Throwable why) {
                synchronized (Connections.this) {
                    failure = why;
                }
            }
        };
    }

    private synchronized void add(int number, ChannelPage result) {
        if (number != page) {
            return;
        }
        for (int i = 0; i < result.channels.size(); i++) {
            channels.addElement(result.channels.elementAt(i));
        }
        page++;
        complete = !result.hasMore || page > MAX_PAGES;
    }
}
