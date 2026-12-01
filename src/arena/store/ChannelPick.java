package arena.store;

import arena.api.Channel;

/**
 * Choosing channels for one block: first those it is in already, then the
 * recently used ones, then all others by name, narrowed by digit search. Up to
 * MAX can be added to those it is in.
 */
public final class ChannelPick {
    /** Channels one block can be sent to at once. */
    public static final int MAX = 20;

    /* All channels in the order shown, and each title as keypad digits. */
    private final Channel[] ordered;
    private final String[] keys;
    private final boolean[] marked;
    /* Whether the block is in each already. */
    private final boolean[] connected;
    /* Where the connected ones and then the recently used ones end. */
    private final int held;
    private final int recent;
    /* Indexes into ordered of those that match the search. */
    private final int[] shown;
    private int shownCount;
    private String typed = "";

    /** @param preselected channel ids to mark; unknown ones are dropped */
    public ChannelPick(ChannelList list, Recents recents, long[] preselected) {
        this(list, recents, preselected, new long[0]);
    }

    /** @param connectedIds the channels the block is in, which are all to be listed */
    public ChannelPick(ChannelList list, Recents recents, long[] preselected,
            long[] connectedIds) {
        int size = list == null ? 0 : list.size();
        ordered = new Channel[size];
        keys = new String[size];
        marked = new boolean[size];
        connected = new boolean[size];
        shown = new int[size];

        boolean[] placed = new boolean[size];
        int n = byName(list, placed, connectedIds, 0);
        held = n;
        for (int i = 0; i < recents.used.length; i++) {
            for (int j = 0; j < size; j++) {
                if (!placed[j] && list.get(j).id == recents.used[i]) {
                    ordered[n++] = list.get(j);
                    placed[j] = true;
                    break;
                }
            }
        }
        recent = n;
        byName(list, placed, null, n);

        int added = 0;
        for (int i = 0; i < size; i++) {
            keys[i] = Keypad.keys(ordered[i].title);
            connected[i] = i < held;
            if (contains(preselected, ordered[i].id) && (connected[i] || added < MAX)) {
                marked[i] = true;
                added += connected[i] ? 0 : 1;
            }
        }
        filter();
    }

    /*
     * Places, from n on and in the order of their names, the channels not yet
     * placed whose ids are among these, or all of them if none are given.
     *
     * @return where the next one goes
     */
    private int byName(ChannelList list, boolean[] placed, long[] ids, int n) {
        int size = placed.length;
        String[] names = new String[size - n];
        int count = 0;
        for (int j = 0; j < size; j++) {
            if (!placed[j] && (ids == null || contains(ids, list.get(j).id))) {
                Channel c = list.get(j);
                String name = c.title.toLowerCase();
                // Insertion sort by name; the lists are short.
                int at = count++;
                while (at > 0 && names[at - 1].compareTo(name) > 0) {
                    names[at] = names[at - 1];
                    ordered[n + at] = ordered[n + at - 1];
                    at--;
                }
                names[at] = name;
                ordered[n + at] = c;
                placed[j] = true;
            }
        }
        return n + count;
    }

    /** Channels that match the search. */
    public int size() {
        return shownCount;
    }

    public Channel get(int row) {
        return ordered[shown[row]];
    }

    public boolean isMarked(int row) {
        return marked[shown[row]];
    }

    /** Whether the block is in the channel of this row already. */
    public boolean isConnected(int row) {
        return connected[shown[row]];
    }

    /** Whether the channel with this id is marked, shown or not. */
    public boolean isMarkedId(long id) {
        int i = index(id);
        return i >= 0 && marked[i];
    }

    /** Whether the block is in the channel with this id already. */
    public boolean isConnectedId(long id) {
        int i = index(id);
        return i >= 0 && connected[i];
    }

    /** The row showing this channel, or -1. */
    public int find(long id) {
        for (int row = 0; row < shownCount; row++) {
            if (ordered[shown[row]].id == id) {
                return row;
            }
        }
        return -1;
    }

    /** Whether this row is the first of the recently used ones or of the rest. */
    public boolean startsRest(int row) {
        if (row <= 0) {
            return false;
        }
        int here = shown[row];
        int before = shown[row - 1];
        return (held > 0 && here >= held && before < held)
                || (recent > held && here >= recent && before < recent);
    }

    /** @return false if no more channels can be marked */
    public boolean toggle(int row) {
        return flip(shown[row]);
    }

    /** Like toggle(), by id. @return false also if there is no such channel */
    public boolean toggleId(long id) {
        int i = index(id);
        return i >= 0 && flip(i);
    }

    /** Unmarks every channel. */
    public void clearMarks() {
        for (int i = 0; i < marked.length; i++) {
            marked[i] = false;
        }
    }

    /** Marks exactly those the block is in. */
    public void revert() {
        for (int i = 0; i < marked.length; i++) {
            marked[i] = connected[i];
        }
    }

    public int markedCount() {
        int n = 0;
        for (int i = 0; i < marked.length; i++) {
            n += marked[i] ? 1 : 0;
        }
        return n;
    }

    /** The marked channels, including those the search hides. */
    public long[] markedIds() {
        return ids(true, true);
    }

    /** The marked channels the block is not in. */
    public long[] added() {
        return ids(true, false);
    }

    /** The channels the block is in that are not marked. */
    public long[] removed() {
        long[] ids = new long[held];
        int n = 0;
        for (int i = 0; i < held; i++) {
            if (!marked[i]) {
                ids[n++] = ordered[i].id;
            }
        }
        long[] some = new long[n];
        System.arraycopy(ids, 0, some, 0, n);
        return some;
    }

    public String typed() {
        return typed;
    }

    /** Narrows or widens the search to these digits. */
    public void search(String digits) {
        typed = digits;
        filter();
    }

    private boolean flip(int i) {
        if (!marked[i] && !connected[i] && added().length >= MAX) {
            return false;
        }
        marked[i] = !marked[i];
        return true;
    }

    private long[] ids(boolean wanted, boolean withConnected) {
        int count = 0;
        for (int i = 0; i < marked.length; i++) {
            count += marked[i] == wanted && (withConnected || !connected[i]) ? 1 : 0;
        }
        long[] ids = new long[count];
        int n = 0;
        for (int i = 0; i < marked.length; i++) {
            if (marked[i] == wanted && (withConnected || !connected[i])) {
                ids[n++] = ordered[i].id;
            }
        }
        return ids;
    }

    private int index(long id) {
        for (int i = 0; i < ordered.length; i++) {
            if (ordered[i].id == id) {
                return i;
            }
        }
        return -1;
    }

    private void filter() {
        shownCount = 0;
        for (int i = 0; i < ordered.length; i++) {
            if (Keypad.matches(keys[i], typed)) {
                shown[shownCount++] = i;
            }
        }
    }

    private static boolean contains(long[] ids, long id) {
        for (int i = 0; i < ids.length; i++) {
            if (ids[i] == id) {
                return true;
            }
        }
        return false;
    }
}
