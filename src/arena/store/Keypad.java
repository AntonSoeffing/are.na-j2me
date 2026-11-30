package arena.store;

/**
 * Searching titles with one key press per letter, as in a phone book: 2 stands
 * for a, b and c, and so on. What is typed must begin at the start of a word
 * and may run on into the following ones.
 */
public final class Keypad {
    private static final String LETTERS = "22233344455566677778889999";
    /* Letters with marks from 0xE0 to 0xFF, as plain ones; a space for none. */
    private static final String PLAIN = "aaaaaaaceeeeiiiidnooooo ouuuuyty";
    private static final char GAP = ' ';

    private Keypad() {
    }

    /**
     * A title as the keys that would type it, with a space wherever a word may
     * end.
     */
    public static String keys(String title) {
        StringBuffer keys = new StringBuffer(title.length());
        for (int i = 0; i < title.length(); i++) {
            char c = Character.toLowerCase(title.charAt(i));
            // CLDC need not know the case of letters beyond ASCII.
            if (c >= 0xc0 && c <= 0xde && c != 0xd7) {
                c += 32;
            }
            if (c == 0xdf) {
                c = 's';
            } else if (c >= 0xe0 && c <= 0xff) {
                c = PLAIN.charAt(c - 0xe0);
            }
            if (c >= 'a' && c <= 'z') {
                keys.append(LETTERS.charAt(c - 'a'));
            } else if (c >= '0' && c <= '9') {
                keys.append(c);
            } else {
                keys.append(GAP);
            }
        }
        return keys.toString();
    }

    /**
     * @param keys  a title as keys() gives it
     * @param typed digits
     */
    public static boolean matches(String keys, String typed) {
        int length = keys.length();
        if (typed.length() == 0) {
            return true;
        }
        for (int start = 0; start < length; start++) {
            if (keys.charAt(start) == GAP || (start > 0 && keys.charAt(start - 1) != GAP)) {
                continue;
            }
            int found = 0;
            for (int i = start; i < length; i++) {
                char c = keys.charAt(i);
                if (c == GAP) {
                    continue;
                }
                if (c != typed.charAt(found)) {
                    break;
                }
                if (++found == typed.length()) {
                    return true;
                }
            }
        }
        return false;
    }
}
