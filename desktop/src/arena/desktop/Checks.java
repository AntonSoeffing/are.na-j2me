package arena.desktop;

import java.util.Arrays;

/** Counting assertions for the desktop tests. */
final class Checks {
    static int count;

    private Checks() {
    }

    static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
        count++;
    }

    static void equal(Object expected, Object actual, String what) {
        check(expected == null ? actual == null : expected.equals(actual),
                what + ": expected " + brief(expected) + ", got " + brief(actual));
    }

    private static String brief(Object o) {
        String s = String.valueOf(o);
        return s.length() <= 200 ? s : s.substring(0, 200) + "... (" + s.length() + " characters)";
    }

    static void equal(byte[] expected, byte[] actual, String what) {
        check(Arrays.equals(expected, actual), what + ": " + actual.length
                + " bytes differ from the " + expected.length + " expected");
    }
}
