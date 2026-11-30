package arena.api;

/** Reads the dates the API sends, such as 2026-07-08T13:43:41.123+01:00. */
public final class Timestamp {
    private Timestamp() {
    }

    /** Seconds since 1970 in UTC, or 0 if the text is not such a date. */
    public static long parse(String s) {
        if (s == null || s.length() < 20 || s.charAt(4) != '-' || s.charAt(7) != '-'
                || s.charAt(10) != 'T' || s.charAt(13) != ':' || s.charAt(16) != ':') {
            return 0;
        }
        int year = digits(s, 0, 4);
        int month = digits(s, 5, 2);
        int day = digits(s, 8, 2);
        int hour = digits(s, 11, 2);
        int minute = digits(s, 14, 2);
        int second = digits(s, 17, 2);
        if (year < 0 || month < 1 || month > 12 || day < 1 || day > 31
                || hour < 0 || minute < 0 || second < 0) {
            return 0;
        }
        int p = 19;
        if (s.charAt(p) == '.') {
            p++;
            while (p < s.length() && s.charAt(p) >= '0' && s.charAt(p) <= '9') {
                p++;
            }
        }
        if (p >= s.length()) {
            return 0;
        }
        int offset = 0;
        char zone = s.charAt(p);
        if (zone == '+' || zone == '-') {
            if (s.length() != p + 6 || s.charAt(p + 3) != ':') {
                return 0;
            }
            int hours = digits(s, p + 1, 2);
            int minutes = digits(s, p + 4, 2);
            if (hours < 0 || minutes < 0) {
                return 0;
            }
            offset = (hours * 60 + minutes) * 60;
            if (zone == '-') {
                offset = -offset;
            }
        } else if (zone != 'Z' || s.length() != p + 1) {
            return 0;
        }

        // Days since 1970-01-01, counting years from March.
        int y = month <= 2 ? year - 1 : year;
        int era = y / 400;
        int yearOfEra = y - era * 400;
        int dayOfYear = (153 * ((month + 9) % 12) + 2) / 5 + day - 1;
        long days = era * 146097L + yearOfEra * 365 + yearOfEra / 4
                - yearOfEra / 100 + dayOfYear - 719468;
        return days * 86400 + hour * 3600 + minute * 60 + second - offset;
    }

    /* The value of count digits at p, or -1. */
    private static int digits(String s, int p, int count) {
        int value = 0;
        for (int i = p; i < p + count; i++) {
            int digit = s.charAt(i) - '0';
            if (digit < 0 || digit > 9) {
                return -1;
            }
            value = value * 10 + digit;
        }
        return value;
    }
}
