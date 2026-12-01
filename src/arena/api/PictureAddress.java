package arena.api;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Hashtable;

/**
 * Addresses of a picture at the size it is to be shown. Are.na's picture server
 * makes any size asked for: the address is a description of what is wanted, in
 * base64. That is not part of the documented API, so a picture whose made-up
 * address is refused is asked for as Are.na offered it.
 */
public final class PictureAddress {
    private static final String SERVER = "https://images.are.na/";
    private static final String BUCKET = "arena_images";
    private static final String DIGITS =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    /* Offered addresses for which the server would make no other size. */
    private static final Hashtable refused = new Hashtable();

    private PictureAddress() {
    }

    /**
     * A still picture, as a JPEG that fits a square of this side; of an animated
     * one the first frame. What is see-through becomes white.
     *
     * @param url the address Are.na offered
     */
    public static String still(String url, int side) {
        String key = key(url);
        return key == null ? url : made(key, side,
                "\"flatten\":{\"background\":{\"r\":255,\"g\":255,\"b\":255}},"
                        + "\"toFormat\":\"jpeg\",\"jpeg\":{\"quality\":70},\"rotate\":null");
    }

    /** An animated GIF that fits a square of this side, in fewer colours. */
    public static String animation(String url, int side) {
        String key = key(url);
        return key == null ? url : made(key, side, "\"gif\":{\"colours\":64,\"dither\":0}");
    }

    /** From now on the offered address is used for this picture. */
    public static void refuse(String url) {
        refused.put(url, url);
    }

    private static String made(String key, int side, String edits) {
        String wanted = "{\"bucket\":\"" + BUCKET + "\",\"key\":\"" + key + "\",\"edits\":{"
                + "\"resize\":{\"width\":" + side + ",\"height\":" + side
                + ",\"fit\":\"inside\",\"withoutEnlargement\":true}," + edits + "}}";
        try {
            return SERVER + encode(wanted.getBytes("UTF-8"));
        } catch (IOException e) {
            throw new RuntimeException(e.toString());
        }
    }

    /* The name under which the server holds the picture, or null if unknown. */
    private static String key(String url) {
        if (refused.containsKey(url)) {
            return null;
        }
        String key = null;
        try {
            if (url.startsWith(SERVER)) {
                byte[] bytes = decode(url.substring(SERVER.length()));
                if (bytes != null) {
                    String offered = new String(bytes, "UTF-8");
                    if (offered.indexOf("\"bucket\":\"" + BUCKET + "\"") >= 0) {
                        key = member(offered, "key");
                    }
                }
            } else if (Address.host(url).endsWith(".cloudfront.net")) {
                // A GIF is offered as the file itself, named by its key.
                String path = Address.path(url);
                int end = path.indexOf('?');
                path = path.substring(1, end < 0 ? path.length() : end);
                if (path.toLowerCase().endsWith(".gif")) {
                    key = path;
                }
            }
        } catch (IOException e) {
            return null;
        } catch (RuntimeException e) {
            // The phone throws this for bytes that are not text.
            return null;
        }
        // Nothing that could change the description around it.
        if (key == null || key.length() == 0 || key.indexOf('"') >= 0
                || key.indexOf('\\') >= 0) {
            return null;
        }
        return key;
    }

    /* The string value of a member, taken as it stands; null if there is none. */
    private static String member(String json, String name) {
        String start = "\"" + name + "\":\"";
        int from = json.indexOf(start);
        if (from < 0) {
            return null;
        }
        from += start.length();
        int to = json.indexOf('"', from);
        return to < 0 ? null : json.substring(from, to);
    }

    static String encode(byte[] data) {
        StringBuffer out = new StringBuffer((data.length + 2) / 3 * 4);
        for (int i = 0; i < data.length; i += 3) {
            int n = data.length - i;
            int bits = (data[i] & 255) << 16 | (n > 1 ? (data[i + 1] & 255) << 8 : 0)
                    | (n > 2 ? data[i + 2] & 255 : 0);
            out.append(DIGITS.charAt(bits >> 18)).append(DIGITS.charAt((bits >> 12) & 63));
            out.append(n > 1 ? DIGITS.charAt((bits >> 6) & 63) : '=');
            out.append(n > 2 ? DIGITS.charAt(bits & 63) : '=');
        }
        return out.toString();
    }

    /* The bytes, or null if this is not base64. */
    static byte[] decode(String s) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(s.length() * 3 / 4);
        int bits = 0;
        int held = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '=') {
                break;
            }
            int value = DIGITS.indexOf(c);
            if (value < 0) {
                return null;
            }
            bits = (bits << 6 | value) & 0xffffff;
            held += 6;
            if (held >= 8) {
                held -= 8;
                out.write(bits >> held);
            }
        }
        return out.toByteArray();
    }
}
