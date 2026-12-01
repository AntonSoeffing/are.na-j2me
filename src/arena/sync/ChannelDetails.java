package arena.sync;

import arena.api.ArenaApi;
import arena.api.ChannelInfo;
import arena.net.HttpClient;
import java.io.IOException;

/**
 * What a channel's page says about it. A copy seen before is shown at once, and
 * then asked for again.
 */
public final class ChannelDetails implements Loader.Source {
    private static final int CACHED = 0;
    private static final int PAGE = 1;
    private static final int FOLLOWERS = 2;
    private static final int DONE = 3;

    private final Uploader.Source tokens;
    private final long channel;
    /* May be null. */
    private final Cache cache;

    private ChannelInfo info;
    private int step = CACHED;
    private Throwable failure;

    public ChannelDetails(Uploader.Source tokens, long channel, Cache cache) {
        this.tokens = tokens;
        this.channel = channel;
        this.cache = cache;
    }

    /** What is known so far, or null. */
    public synchronized ChannelInfo info() {
        return info;
    }

    /** Why it could not be asked for, or null. */
    public synchronized Throwable failure() {
        return failure;
    }

    public synchronized void retry() {
        failure = null;
    }

    /** Whether next() has something to offer. */
    public synchronized boolean needsMore() {
        return failure == null && step != DONE;
    }

    public synchronized Loader.Task next() {
        if (!needsMore()) {
            return null;
        }
        final int current = step;
        return new Loader.Task() {
            public String host() {
                return ArenaApi.HOST;
            }

            public void run(HttpClient http) throws Exception {
                if (current == CACHED) {
                    byte[] stored = cache == null ? null : cache.get(key());
                    keep(current, stored == null ? null : ChannelInfo.decode(stored), 0);
                    return;
                }
                String token = tokens.token();
                if (token == null) {
                    throw new IOException("Not set up yet");
                }
                ArenaApi api = new ArenaApi(http, token);
                if (current == PAGE) {
                    keep(current, api.channelInfo(channel), 0);
                } else {
                    keep(current, null, api.followers(channel));
                }
            }

            public void failed(Throwable why) {
                synchronized (ChannelDetails.this) {
                    failure = why;
                }
            }
        };
    }

    private String key() {
        return "info:" + channel;
    }

    private synchronized void keep(int done, ChannelInfo found, int followers)
            throws IOException {
        if (done != step) {
            return;
        }
        if (done == FOLLOWERS) {
            info.followers = followers;
            if (cache != null) {
                cache.put(key(), info.encode());
            }
        } else if (found != null) {
            // The number counted before stands until it is counted again.
            if (info != null && found.followers < 0) {
                found.followers = info.followers;
            }
            info = found;
        }
        step++;
    }
}
