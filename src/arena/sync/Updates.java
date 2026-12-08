package arena.sync;

import arena.net.Dialer;
import arena.net.HttpClient;
import arena.net.HttpResponse;
import arena.net.HttpStatusException;
import arena.net.NoConnectionException;
import arena.net.ResponseHandler;
import arena.store.BlobStore;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Whether a newer version of the app is published, and when the user was last
 * asked about it. It only reads the published JAD; installing is the phone's own
 * business, which is handed the JAD's address. Where to look comes from the
 * build: without it there is no updater.
 */
public final class Updates {
    /** Milliseconds between the checks made unasked. */
    public static final long EVERY = 24 * 60 * 60000L;
    /** Milliseconds without the question after it has been put. */
    public static final long SILENCE = 3 * EVERY;
    /* Between checks made unasked that fail, as without a network. */
    private static final long RETRY_AFTER = 60 * 60000L;
    private static final int RETRY_DELAY = 1500;
    /* A signed JAD of this app is about 3 KB. */
    private static final int MOST = 8192;
    private static final int LONGEST_NOTE = 120;
    private static final String NAME = "Are.na";
    private static final String VENDOR = "Arena J2ME";
    private static final String HEADERS = "User-Agent: Arena-J2ME\r\nAccept-Encoding: gzip\r\n";
    private static final String PLAIN = "http://";

    /** What a JAD says about the version it describes. */
    public static final class Offer {
        public final String version;
        /** What is new, or empty. */
        public final String note;
        /** Bytes of the JAR, or 0 if not told. */
        public final int size;

        Offer(String version, String note, int size) {
            this.version = version;
            this.note = note;
            this.size = size;
        }
    }

    private final BlobStore store;
    private int entry;
    /* What is kept between runs. */
    private long checkedAt;
    private long askedAt;
    private String offered = "";
    private String note = "";
    private int size;

    /* All null until configured with an address. */
    private Dialer dialer;
    private String url;
    private String host;
    private String path;
    private String installed = "";
    private Runnable listener;
    /* The connection of the check under way, or null. */
    private HttpClient checking;
    private String status = "";
    /* When a check was last made unasked, in this run. */
    private long tried;

    public Updates(BlobStore store) {
        this.store = store;
    }

    /**
     * @param url       the "http://host/path" address of the published JAD, or null
     * @param installed the version now running
     * @param dialer    makes the unencrypted connections for it
     */
    public synchronized void configure(String url, String installed, Dialer dialer) {
        this.installed = installed == null ? "" : installed.trim();
        if (url == null) {
            return;
        }
        url = url.trim();
        int slash = url.indexOf('/', PLAIN.length());
        if (!url.startsWith(PLAIN) || slash <= PLAIN.length()) {
            return;
        }
        this.url = url;
        this.dialer = dialer;
        host = url.substring(PLAIN.length(), slash);
        path = url.substring(slash);
        load();
    }

    /** Whom to tell when a check has finished, well or not. */
    public synchronized void setListener(Runnable listener) {
        this.listener = listener;
    }

    /** Whether this build knows where to look. */
    public synchronized boolean isOn() {
        return url != null;
    }

    /** The address the phone is to install from. */
    public synchronized String url() {
        return url;
    }

    public synchronized String host() {
        return host;
    }

    public synchronized String installed() {
        return installed;
    }

    public synchronized boolean isChecking() {
        return checking != null;
    }

    /** Empty before any check of this run, "ok", or why the last one failed. */
    public synchronized String status() {
        return status;
    }

    /** When the published version was last read, in milliseconds; 0 for never. */
    public synchronized long checkedAt() {
        return checkedAt;
    }

    /** The version published then, or empty. */
    public synchronized String published() {
        return offered;
    }

    public synchronized String note() {
        return note;
    }

    public synchronized int size() {
        return size;
    }

    /** The published version, if it is above the one running; else null. */
    public synchronized String ready() {
        return url != null && newer(offered, installed) ? offered : null;
    }

    /** Looks, unless that succeeded within the last day or was just tried. */
    public synchronized void checkIfDue(long now) {
        if (url != null && past(now, checkedAt, EVERY) && past(now, tried, RETRY_AFTER)) {
            tried = now;
            check(now);
        }
    }

    /**
     * Whether to bring up unbidden that there is something to install. A true
     * answer counts as having asked.
     */
    public synchronized boolean takeQuestion(long now) {
        if (ready() == null || !past(now, askedAt, SILENCE)) {
            return false;
        }
        asked(now);
        return true;
    }

    /** The user has been shown the offer: no question for a while. */
    public synchronized void asked(long now) {
        askedAt = now;
        save();
    }

    /** Looks now, unless a look is under way. */
    public synchronized void check(final long now) {
        if (url == null || checking != null) {
            return;
        }
        final HttpClient http = new HttpClient(host, dialer, RETRY_DELAY);
        final String from = path;
        checking = http;
        new Thread() {
            public void run() {
                final byte[][] body = new byte[1][];
                String how;
                Offer offer = null;
                try {
                    http.get(from, HEADERS, new ResponseHandler() {
                        public void handle(HttpResponse response) throws IOException {
                            body[0] = bytes(response.body());
                        }
                    });
                    offer = offer(body[0]);
                    // Such as the page of a network that wants a login first.
                    how = offer == null ? "Not the app's descriptor" : "ok";
                } catch (Throwable e) {
                    how = describe(e);
                } finally {
                    http.close();
                }
                finished(http, now, offer, how);
            }
        }.start();
    }

    private void finished(HttpClient http, long now, Offer offer, String how) {
        Runnable tell;
        synchronized (this) {
            if (checking != http) {
                // Broken off.
                return;
            }
            checking = null;
            status = how;
            if (offer != null) {
                checkedAt = now;
                offered = offer.version;
                note = offer.note;
                size = offer.size;
                save();
            }
            tell = listener;
        }
        if (tell != null) {
            tell.run();
        }
    }

    /** Breaks off the check under way. */
    public void stop() {
        HttpClient http;
        synchronized (this) {
            http = checking;
            checking = null;
        }
        if (http != null) {
            http.abort();
        }
    }

    private void load() {
        try {
            int[] ids = store.ids();
            if (ids.length == 0) {
                return;
            }
            entry = ids[0];
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(store.get(entry)));
            if (in.readUnsignedByte() == 1) {
                checkedAt = in.readLong();
                offered = in.readUTF();
                note = in.readUTF();
                size = in.readInt();
                askedAt = in.readLong();
            }
        } catch (IOException ignored) {
            // The next check finds it all again.
        }
    }

    private void save() {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte(1);
            out.writeLong(checkedAt);
            out.writeUTF(offered);
            out.writeUTF(note);
            out.writeInt(size);
            out.writeLong(askedAt);
            out.close();
            if (entry == 0) {
                entry = store.add(bytes.toByteArray());
            } else {
                store.set(entry, bytes.toByteArray());
            }
        } catch (IOException ignored) {
            // With no room it holds for this run only.
        }
    }

    /* A clock put back must not stop things until it catches up. */
    private static boolean past(long now, long last, long wait) {
        return now - last >= wait || now < last;
    }

    private static String describe(Throwable e) {
        if (e instanceof NoConnectionException) {
            return e.getMessage();
        }
        if (e instanceof HttpStatusException) {
            return "Server error " + ((HttpStatusException) e).status;
        }
        if (e instanceof IOException) {
            return "Network: " + (e.getMessage() == null ? e.toString() : e.getMessage());
        }
        if (e instanceof SecurityException) {
            return "Network access was not allowed";
        }
        return e.toString();
    }

    /* The whole body, or a little more than MOST of one that is too long. */
    private static byte[] bytes(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[512];
        while (out.size() <= MOST) {
            int n = in.read(buffer);
            if (n < 0) {
                break;
            }
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    /**
     * Reads a JAD, one character per byte. Null unless it is a whole one of this
     * app's with a version.
     */
    public static Offer offer(byte[] jad) {
        if (jad.length > MOST) {
            return null;
        }
        char[] chars = new char[jad.length];
        for (int i = 0; i < jad.length; i++) {
            chars[i] = (char) (jad[i] & 255);
        }
        String text = new String(chars);
        String version = value(text, "MIDlet-Version");
        if (!NAME.equals(value(text, "MIDlet-Name"))
                || !VENDOR.equals(value(text, "MIDlet-Vendor")) || parts(version) == null) {
            return null;
        }
        int size = 0;
        String length = value(text, "MIDlet-Jar-Size");
        if (length != null) {
            try {
                size = Math.max(Integer.parseInt(length), 0);
            } catch (NumberFormatException ignored) {
            }
        }
        String note = value(text, "Arena-Note");
        StringBuffer clean = new StringBuffer();
        for (int i = 0; note != null && i < note.length() && clean.length() < LONGEST_NOTE; i++) {
            char c = note.charAt(i);
            clean.append(c < ' ' ? ' ' : c);
        }
        return new Offer(version, clean.toString(), size);
    }

    /* The value of an attribute, with the lines that continue it; or null. */
    private static String value(String jad, String name) {
        StringBuffer found = null;
        int start = 0;
        while (start < jad.length()) {
            int end = jad.indexOf('\n', start);
            if (end < 0) {
                end = jad.length();
            }
            int stop = end > start && jad.charAt(end - 1) == '\r' ? end - 1 : end;
            String line = jad.substring(start, stop);
            start = end + 1;
            if (found != null) {
                if (!line.startsWith(" ")) {
                    break;
                }
                found.append(line.substring(1));
            } else if (line.startsWith(name + ":")) {
                found = new StringBuffer(line.substring(name.length() + 1));
            }
        }
        return found == null ? null : found.toString().trim();
    }

    /** Whether the first version is above the second: 0.11.10 is above 0.11.9. */
    public static boolean newer(String version, String than) {
        int[] a = parts(version);
        int[] b = parts(than);
        if (a == null || b == null) {
            return false;
        }
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) {
                return a[i] > b[i];
            }
        }
        return false;
    }

    /* Up to three numbers with dots between, as {major, minor, micro}; or null. */
    private static int[] parts(String version) {
        if (version == null) {
            return null;
        }
        int[] parts = new int[3];
        int at = 0;
        int digits = 0;
        for (int i = 0; i < version.length(); i++) {
            char c = version.charAt(i);
            if (c >= '0' && c <= '9' && digits < 4) {
                parts[at] = parts[at] * 10 + c - '0';
                digits++;
            } else if (c == '.' && digits > 0 && at < 2) {
                at++;
                digits = 0;
            } else {
                return null;
            }
        }
        return digits > 0 ? parts : null;
    }
}
