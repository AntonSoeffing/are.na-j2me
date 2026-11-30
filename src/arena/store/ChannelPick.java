package arena.store;

import arena.api.Channel;

/**
 * Choosing channels for one block: the recently used ones first, then all by
 * name, narrowed by digit search, with up to MAX of them marked.
 */
public final class ChannelPick {
    /** Channels one block can go to. */
    public static final int MAX = 20;

    /* All channels in the order shown, and each title as keypad digits. */
    private final Channel[] ordered;
    private final String[] keys;
    private final boolean[] marked;
    /* How many at the start are recently used ones. */
    private final int recent;
    /* Indexes into ordered of those that match the search. */
    private final int[] shown;
    private int shownCount;
    private int selected;
    private String typed = "";

    /** @param preselected channel ids to mark; unknown ones are dropped */
    public ChannelPick(ChannelList list, Recents recents, long[] preselected) {
        int size = list == null ? 0 : list.size();
        ordered = new Channel[size];
        keys = new String[size];
        marked = new boolean[size];
        shown = new int[size];

        boolean[] placed = new boolean[size];
        int n = 0;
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
        Channel[] others = new Channel[size - n];
        String[] names = new String[size - n];
        int count = 0;
        for (int j = 0; j < size; j++) {
            if (!placed[j]) {
                Channel c = list.get(j);
                String name = c.title.toLowerCase();
                // Insertion sort by name; the lists are short.
                int at = count++;
                while (at > 0 && names[at - 1].compareTo(name) > 0) {
                    names[at] = names[at - 1];
                    others[at] = others[at - 1];
                    at--;
                }
                names[at] = name;
                others[at] = c;
            }
        }
        System.arraycopy(others, 0, ordered, n, count);

        for (int i = 0; i < size; i++) {
            keys[i] = Keypad.keys(ordered[i].title);
            for (int j = 0; j < preselected.length && selected < MAX; j++) {
                if (preselected[j] == ordered[i].id) {
                    marked[i] = true;
                    selected++;
                    break;
                }
            }
        }
        filter();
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

    /** The row showing this channel, or -1. */
    public int find(long id) {
        for (int row = 0; row < shownCount; row++) {
            if (ordered[shown[row]].id == id) {
                return row;
            }
        }
        return -1;
    }

    /** Whether this row is the first after the recently used ones. */
    public boolean startsRest(int row) {
        return recent > 0 && row > 0 && shown[row] >= recent && shown[row - 1] < recent;
    }

    /** @return false if no more channels can be marked */
    public boolean toggle(int row) {
        int i = shown[row];
        if (!marked[i] && selected == MAX) {
            return false;
        }
        marked[i] = !marked[i];
        selected += marked[i] ? 1 : -1;
        return true;
    }

    public void clearMarks() {
        for (int i = 0; i < marked.length; i++) {
            marked[i] = false;
        }
        selected = 0;
    }

    public int markedCount() {
        return selected;
    }

    /** The marked channels, including those the search hides. */
    public long[] markedIds() {
        long[] ids = new long[selected];
        int n = 0;
        for (int i = 0; i < ordered.length; i++) {
            if (marked[i]) {
                ids[n++] = ordered[i].id;
            }
        }
        return ids;
    }

    public String typed() {
        return typed;
    }

    /** Narrows or widens the search to these digits. */
    public void search(String digits) {
        typed = digits;
        filter();
    }

    private void filter() {
        shownCount = 0;
        for (int i = 0; i < ordered.length; i++) {
            if (Keypad.matches(keys[i], typed)) {
                shown[shownCount++] = i;
            }
        }
    }
}
