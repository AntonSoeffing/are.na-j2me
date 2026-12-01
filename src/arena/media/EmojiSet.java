package arena.media;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Which emoji there are pictures of, and where in a text they stand. An emoji
 * can take several characters: the second half of its code point, marks that
 * ask for colour or a skin tone, and further emoji joined to it. Of such a run
 * the first picture is shown.
 */
public final class EmojiSet {
    /* Keys from here on stand for flags: two letters, 26 of each. */
    private static final int FLAGS = 0x200000;
    private static final int LETTER_A = 0x1f1e6;
    /* The largest set that is read. */
    private static final int MOST = 8192;

    private static final int JOINER = 0x200d;
    private static final int AS_TEXT = 0xfe0e;
    private static final int AS_PICTURE = 0xfe0f;

    /* Ascending; a picture's number is the place of its key. */
    private final int[] keys;

    private EmojiSet(int[] keys) {
        this.keys = keys;
    }

    /** A set with nothing in it. */
    public static EmojiSet none() {
        return new EmojiSet(new int[0]);
    }

    /** Reads an index as tools/make-emoji.js writes it. */
    public static EmojiSet read(InputStream in) throws IOException {
        DataInputStream data = new DataInputStream(in);
        int count = data.readInt();
        if (count < 0 || count > MOST) {
            throw new IOException("Not an emoji index");
        }
        int[] keys = new int[count];
        for (int i = 0; i < count; i++) {
            keys[i] = data.readInt();
        }
        return new EmojiSet(keys);
    }

    public int size() {
        return keys.length;
    }

    /**
     * What stands at this place of a text.
     *
     * @return -1 for an ordinary character; else a value for length() and
     *         picture()
     */
    public int match(String s, int at) {
        char first = s.charAt(at);
        // The quick way out: nothing here is below the arrows and signs.
        if (first < 0x200d || keys.length == 0) {
            return -1;
        }
        int point = point(s, at);
        int end = at + size(point);
        if (isMark(point)) {
            // One left over, which has nothing to show.
            return pack(end - at, -1);
        }
        int found = -1;
        if (isLetter(point) && end < s.length() && isLetter(point(s, end))) {
            int second = point(s, end);
            found = find(FLAGS + (point - LETTER_A) * 26 + (second - LETTER_A));
            if (found >= 0) {
                return pack(end + size(second) - at, found);
            }
        }
        found = find(point);
        if (found < 0 || (end < s.length() && s.charAt(end) == AS_TEXT)) {
            return -1;
        }
        while (end < s.length()) {
            int next = point(s, end);
            if (next == JOINER && end + 1 < s.length()) {
                end += 1 + size(point(s, end + 1));
            } else if (next == AS_PICTURE || isSkin(next)) {
                end += size(next);
            } else {
                break;
            }
        }
        return pack(end - at, found);
    }

    /** How many characters a match takes up. */
    public static int length(int match) {
        return match >>> 16;
    }

    /** The number of its picture, or -1 if nothing is to be drawn. */
    public static int picture(int match) {
        return (match & 0xffff) - 1;
    }

    private static int pack(int length, int picture) {
        return length << 16 | (picture + 1);
    }

    private int find(int key) {
        int low = 0;
        int high = keys.length - 1;
        while (low <= high) {
            int middle = (low + high) >> 1;
            if (keys[middle] < key) {
                low = middle + 1;
            } else if (keys[middle] > key) {
                high = middle - 1;
            } else {
                return middle;
            }
        }
        return -1;
    }

    private static int point(String s, int at) {
        char c = s.charAt(at);
        if (c >= 0xd800 && c < 0xdc00 && at + 1 < s.length()) {
            char low = s.charAt(at + 1);
            if (low >= 0xdc00 && low < 0xe000) {
                return 0x10000 + ((c - 0xd800) << 10) + (low - 0xdc00);
            }
        }
        return c;
    }

    private static int size(int point) {
        return point >= 0x10000 ? 2 : 1;
    }

    private static boolean isLetter(int point) {
        return point >= LETTER_A && point < LETTER_A + 26;
    }

    private static boolean isSkin(int point) {
        return point >= 0x1f3fb && point <= 0x1f3ff;
    }

    private static boolean isMark(int point) {
        return point == JOINER || point == AS_TEXT || point == AS_PICTURE || isSkin(point);
    }
}
