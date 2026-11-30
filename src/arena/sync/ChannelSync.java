package arena.sync;

import arena.api.ArenaApi;
import arena.api.Channel;
import arena.api.ChannelPage;
import arena.store.ChannelList;
import java.io.IOException;
import java.util.Hashtable;
import java.util.Vector;

/**
 * Fetches the whole channel list and puts the recently changed channels first.
 * Nothing is kept unless every page arrives.
 */
public final class ChannelSync {
    /* The API gives out no more than 10,000 results. */
    private static final int MAX_PAGES = 100;

    public interface Progress {
        void fetched(int channels, int total);
    }

    private ChannelSync() {
    }

    public static ChannelList fetch(ArenaApi api, long userId, Progress progress)
            throws IOException {
        Vector all = new Vector();
        // A channel changed during the fetch moves to the front and can show up twice.
        Hashtable seen = new Hashtable();
        int page = 1;
        ChannelPage result;
        do {
            result = api.channels(userId, page);
            for (int i = 0; i < result.channels.size(); i++) {
                Channel channel = (Channel) result.channels.elementAt(i);
                Long id = new Long(channel.id);
                if (seen.put(id, id) == null) {
                    all.addElement(channel);
                }
            }
            progress.fetched(all.size(), result.total);
            page++;
        } while (result.hasMore && page <= MAX_PAGES);

        Channel[] channels = new Channel[all.size()];
        all.copyInto(channels);
        sort(channels, new Channel[channels.length], 0, channels.length);
        return new ChannelList(System.currentTimeMillis(), channels);
    }

    /* Merge sort of channels[from, to), as CLDC has none. */
    private static void sort(Channel[] channels, Channel[] spare, int from, int to) {
        if (to - from < 2) {
            return;
        }
        int middle = (from + to) / 2;
        sort(channels, spare, from, middle);
        sort(channels, spare, middle, to);
        System.arraycopy(channels, from, spare, from, to - from);
        int left = from;
        int right = middle;
        for (int i = from; i < to; i++) {
            if (right >= to || (left < middle && spare[left].updated >= spare[right].updated)) {
                channels[i] = spare[left++];
            } else {
                channels[i] = spare[right++];
            }
        }
    }
}
