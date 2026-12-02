package arena.emutest;

import arena.net.Dialer;
import arena.net.Link;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Vector;

/** Answers the app's requests with made-up data, without a network. */
final class FakeAreNa implements Dialer {
    static final int NORMAL = 0;
    /* Never answers, until the connection is closed. */
    static final int SILENT = 1;
    static final int REJECTING = 2;
    /* No connection can be made. */
    static final int OFFLINE = 3;

    private static final String UPLOAD = "/arena_images-temp/uploads/u/p.jpg?signature=1";

    volatile int mode = NORMAL;
    /* If set, answers what it knows before the made-up data does. */
    volatile Showcase showcase;
    /* The next block is created, but its reply is lost. */
    volatile boolean loseBlockReply;
    int dials;
    int requests;
    String lastRequest = "";
    /* The bodies of the block requests that arrived. */
    final Vector blocks = new Vector();
    /* The bodies of the channel requests that arrived. */
    final Vector channels = new Vector();
    /* The bodies of the connection requests that arrived. */
    final Vector connections = new Vector();
    /* The descriptions of the still and moving pictures asked for. */
    final Vector stills = new Vector();
    final Vector animations = new Vector();
    /* The connections that were asked to be removed. */
    final Vector removals = new Vector();
    /* The first lines of all requests, with the host asked. */
    final Vector log = new Vector();
    /* The length of the last file uploaded, and its request. */
    volatile int uploaded = -1;
    volatile String lastPut = "";

    public synchronized Link dial(String host, int port) throws IOException {
        if (mode == OFFLINE) {
            throw new IOException("no network here");
        }
        dials++;
        return new Connection(host);
    }

    /* How many requests so far began like this. */
    int count(String start) {
        int n = 0;
        for (int i = 0; i < log.size(); i++) {
            if (((String) log.elementAt(i)).startsWith(start)) {
                n++;
            }
        }
        return n;
    }

    private final class Connection implements Link {
        private final String host;
        private final ByteArrayOutputStream sent = new ByteArrayOutputStream();
        private InputStream reply;
        private boolean closed;

        Connection(String host) {
            this.host = host;
        }

        public InputStream input() {
            return new InputStream() {
                public int read() throws IOException {
                    byte[] one = new byte[1];
                    return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
                }

                public int read(byte[] b, int off, int len) throws IOException {
                    InputStream from = await();
                    return from.read(b, off, len);
                }
            };
        }

        public OutputStream output() {
            return new OutputStream() {
                public void write(int b) {
                    sent.write(b);
                }

                public void write(byte[] b, int off, int len) {
                    sent.write(b, off, len);
                }

                public void flush() throws IOException {
                    lastRequest = new String(sent.toByteArray());
                    sent.reset();
                    requests++;
                    log.addElement(host + " " + lastRequest.substring(0,
                            lastRequest.indexOf(" HTTP/1.1")));
                    answer(lastRequest);
                }
            };
        }

        public void expectTraffic(boolean expected) {
        }

        public void allowDelay(int milliseconds) {
        }

        public synchronized void close() {
            closed = true;
            notifyAll();
        }

        private synchronized InputStream await() throws IOException {
            while (!closed && reply == null) {
                try {
                    wait();
                } catch (InterruptedException e) {
                    throw new IOException("interrupted");
                }
            }
            if (closed) {
                throw new IOException("closed");
            }
            return reply;
        }

        private synchronized void answer(String request) throws IOException {
            if (mode == SILENT) {
                reply = null;
                return;
            }
            String body = request.substring(request.indexOf("\r\n\r\n") + 4);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (mode == REJECTING) {
                text(out, "HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\n\r\n");
            } else if (showcase != null && showcase.answer(request, out)) {
                // Answered with the showcase's own data.
            } else if (request.startsWith("GET /v3/me ")) {
                body(out, "{\"id\":42,\"type\":\"User\",\"name\":\"Test Person\"}");
            } else if (request.startsWith("GET /v3/ping ")) {
                body(out, "{}");
            } else if (request.startsWith("POST /v3/uploads/presign ")) {
                body(out, "{\"files\":[{\"upload_url\":\"https://s3.amazonaws.com" + UPLOAD
                        + "\",\"key\":\"uploads/u/p.jpg\"}],\"expires_in\":3600}");
            } else if (request.startsWith("PUT " + UPLOAD + " ")) {
                uploaded = body.length();
                lastPut = request;
                body(out, "");
            } else if (request.startsWith("POST /v3/channels ")) {
                channels.addElement(body);
                body(out, "{\"id\":999,\"type\":\"Channel\",\"title\":\"Made on the phone\","
                        + "\"visibility\":\"private\"}");
            } else if (request.startsWith("POST /v3/blocks ")) {
                blocks.addElement(body);
                if (loseBlockReply) {
                    loseBlockReply = false;
                } else {
                    body(out, "{}");
                }
            } else if (request.startsWith("GET /pic/")) {
                byte[] picture = unhex(Fixtures.PHOTO_JPEG_HEX);
                text(out, "HTTP/1.1 200 OK\r\nContent-Type: image/jpeg\r\nContent-Length: "
                        + picture.length + "\r\n\r\n");
                out.write(picture);
            } else if (request.startsWith("GET /ey")) {
                // A picture at a size: the address describes what is wanted.
                String wanted = unbase64(request.substring(5, request.indexOf(" HTTP/")));
                boolean moving = wanted.indexOf("\"gif\":{") >= 0;
                byte[] picture = unhex(moving ? Fixtures.ANIMATION_GIF_HEX
                        : Fixtures.PHOTO_JPEG_HEX);
                (moving ? animations : stills).addElement(wanted);
                text(out, "HTTP/1.1 200 OK\r\nContent-Type: image/gif\r\nContent-Length: "
                        + picture.length + "\r\n\r\n");
                out.write(picture);
            } else if (request.startsWith("GET /v3/channels/")
                    && request.indexOf("/followers?") > 0) {
                body(out, "{\"meta\":{\"total_count\":666},\"data\":[]}");
            } else if (request.startsWith("GET /v3/channels/")
                    && request.indexOf("/connections?") > 0) {
                body(out, parents());
            } else if (request.startsWith("GET /v3/channels/")
                    && request.indexOf("/contents?") < 0) {
                body(out, "{\"id\":100,\"type\":\"Channel\",\"title\":\"Channel number 1 with a "
                        + "title that is long \\ud83c\\udf31\",\"visibility\":\"public\",\"owner\":"
                        + "{\"name\":\"Test Person\"},\"description\":{\"plain\":\"What this channel "
                        + "is for, in a sentence or two.\"},\"counts\":{\"blocks\":28,\"channels\":2,"
                        + "\"collaborators\":1},\"created_at\":\"2016-12-05T21:22:07Z\","
                        + "\"updated_at\":\"2026-07-08T13:43:41Z\"}");
            } else if (request.startsWith("GET /v3/search?query=*&type=Channel&")) {
                body(out, followed());
            } else if (request.startsWith("GET /v3/search?")) {
                body(out, request.indexOf("&type=Channel&") > 0
                        ? foundChannels(false) : listing(1, 3, false));
            } else if (request.startsWith("GET /v3/blocks/")) {
                body(out, "{\"meta\":{},\"data\":[{\"id\":100,\"type\":\"Channel\",\"title\":"
                        + "\"Channel number 1\",\"visibility\":\"private\"},{\"id\":777,"
                        + "\"type\":\"Channel\",\"title\":\"A channel elsewhere\","
                        + "\"visibility\":\"public\"}]}");
            } else if (request.startsWith("DELETE /v3/connections/")) {
                removals.addElement(request.substring(23, request.indexOf(" HTTP/")));
                text(out, "HTTP/1.1 204 No Content\r\n\r\n");
            } else if (request.startsWith("GET /v3/channels/")
                    && request.indexOf("per=100&") > 0) {
                // Looked through for a block's connection.
                body(out, listing(1, 10, false));
            } else if (request.startsWith("POST /v3/connections ")) {
                connections.addElement(body);
                body(out, "{}");
            } else if (request.startsWith("GET /v3/channels/1005/contents")) {
                body(out, listing(1, 0, false));
            } else if (request.startsWith("GET /v3/channels/")
                    && request.indexOf("per=24&page=1&") > 0) {
                body(out, listing(1, 24, true));
            } else if (request.startsWith("GET /v3/channels/")
                    && request.indexOf("per=24&page=2&") > 0) {
                body(out, listing(25, 6, false));
            } else if (request.startsWith("GET /v3/channels/")) {
                body(out, contents());
            } else if (request.indexOf("&page=1 ") > 0) {
                body(out, firstPage());
            } else {
                byte[] packed = unhex(Fixtures.PAGE_TWO_GZIP_HEX);
                text(out, "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n"
                        + "Content-Encoding: gzip\r\n\r\n");
                for (int p = 0; p < packed.length; p += 100) {
                    int n = Math.min(100, packed.length - p);
                    text(out, Integer.toHexString(n) + "\r\n");
                    out.write(packed, p, n);
                    text(out, "\r\n");
                }
                text(out, "0\r\n\r\n");
            }
            reply = new ByteArrayInputStream(out.toByteArray());
            notifyAll();
        }
    }

    /* The blocks created so far, as a channel would list them: just their marks. */
    private String contents() {
        StringBuffer data = new StringBuffer();
        for (int i = 0; i < blocks.size(); i++) {
            String block = (String) blocks.elementAt(i);
            int from = block.indexOf("\"metadata\":");
            int to = block.indexOf('}', from);
            data.append(i > 0 ? "," : "").append('{').append(block.substring(from, to + 1))
                    .append('}');
        }
        return "{\"data\":[" + data + "]}";
    }

    /*
     * Blocks as a channel or a search lists them: a text, an image, a link, a
     * recording, a channel, an embed, a block in the making, then images.
     */
    private static String listing(int first, int count, boolean more) {
        StringBuffer data = new StringBuffer();
        for (int i = first; i < first + count; i++) {
            data.append(i > first ? "," : "").append("{\"id\":").append(1000 + i).append(',')
                    .append(entry(i)).append(",\"user\":{\"name\":\"Test Person\"},")
                    .append("\"created_at\":\"2026-07-08T13:43:41Z\",\"connection\":{\"id\":")
                    .append(5000 + i).append("}}");
        }
        return "{\"meta\":{\"total_count\":" + (count == 24 || first > 1 ? 30 : count)
                + ",\"has_more_pages\":" + more + "},\"data\":[" + data + "]}";
    }

    private static String entry(int i) {
        String picture = "\"image\":{\"small\":{\"src\":\"https://images.are.na/pic/" + i + "\"}}";
        switch (i) {
        case 1:
            // A smile, a heart, a flag and a family, escaped as a server may.
            StringBuffer words = new StringBuffer("A text block, which is long enough to be "
                    + "scrolled. \\ud83d\\ude00\\u2764\\ufe0f\\ud83c\\udde9\\ud83c\\uddea"
                    + "\\ud83d\\udc68\\u200d\\ud83d\\udc69\\u200d\\ud83d\\udc67 end");
            for (int n = 1; n <= 30; n++) {
                words.append("\\nLine number ").append(n);
            }
            return "\"type\":\"Text\",\"title\":null,\"content\":{\"plain\":\"" + words + "\"}";
        case 2:
            return "\"type\":\"Image\",\"title\":\"A picture\"," + picture
                    + ",\"description\":{\"plain\":\"What it shows, in a few words.\"}";
        case 3:
            return "\"type\":\"Link\",\"title\":\"A page about phones\",\"image\":null,"
                    + "\"source\":{\"url\":\"https://example.org/a/rather/long/address/of/a/page\"}";
        case 4:
            return "\"type\":\"Attachment\",\"title\":\"Voice note\",\"attachment\":"
                    + "{\"filename\":\"W910i-note.wav\",\"file_size\":29498}";
        case 5:
            return "\"type\":\"Channel\",\"title\":\"An inner channel\",\"visibility\":"
                    + "\"public\",\"counts\":{\"contents\":0}";
        case 6:
            return "\"type\":\"Embed\",\"title\":\"A film\"";
        case 7:
            return "\"type\":\"PendingBlock\",\"title\":null";
        case 8:
            return "\"type\":\"Image\",\"title\":\"Moving \\u2728\",\"image\":{\"small\":"
                    + "{\"src\":\"https://x.cloudfront.net/a.gif?1\"}}";
        default:
            return "\"type\":\"Image\",\"title\":\"Picture " + i + "\"," + picture;
        }
    }

    private static String parents() {
        StringBuffer data = new StringBuffer();
        String[] visibility = {"public", "closed", "private"};
        for (int i = 0; i < 6; i++) {
            data.append(i > 0 ? "," : "").append("{\"id\":").append(101 + i)
                    .append(",\"type\":\"Channel\",\"title\":\"A channel it is in, ").append(i + 1)
                    .append("\",\"visibility\":\"").append(visibility[i % 3])
                    .append("\",\"counts\":{\"contents\":").append(i * 7).append("}}");
        }
        return "{\"meta\":{\"total_count\":6,\"has_more_pages\":false},\"data\":[" + data + "]}";
    }

    static String unbase64(String s) {
        String digits = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuffer out = new StringBuffer();
        int bits = 0;
        int held = 0;
        for (int i = 0; i < s.length() && s.charAt(i) != '='; i++) {
            bits = (bits << 6 | digits.indexOf(s.charAt(i))) & 0xffffff;
            held += 6;
            if (held >= 8) {
                held -= 8;
                out.append((char) (bits >> held & 255));
            }
        }
        return out.toString();
    }

    private static String followed() {
        return "{\"meta\":{},\"data\":[{\"id\":901,\"type\":\"Channel\",\"title\":"
                + "\"Followed \\ud83c\\udf31 garden\",\"visibility\":\"public\","
                + "\"can\":{\"add_to\":true}},{\"id\":903,\"type\":\"Channel\",\"title\":"
                + "\"Followed and open\",\"visibility\":\"public\",\"can\":{\"add_to\":true}}]}";
    }

    private static String foundChannels(boolean mine) {
        return "{\"meta\":{},\"data\":[{\"id\":" + (mine ? 100 : 901)
                + ",\"type\":\"Channel\",\"title\":\""
                + (mine ? "Channel number 1" : "Gardens of others") + "\",\"visibility\":\""
                + (mine ? "private" : "public") + "\",\"can\":{\"add_to\":true}},"
                + "{\"id\":902,\"type\":\"Channel\",\"title\":\"Not to add to\","
                + "\"can\":{\"add_to\":false}}]}";
    }

    private static String firstPage() {
        String[] visibility = {"private", "public", "closed"};
        StringBuffer data = new StringBuffer();
        for (int i = 0; i < 20; i++) {
            if (i > 0) {
                data.append(',');
            }
            data.append("{\"id\":").append(100 + i)
                    .append(",\"type\":\"Channel\",\"slug\":\"c\",\"title\":\"Channel number ")
                    .append(i + 1).append(i == 2 ? " \\ud83c\\udf31\\ud83d\\udd25" : "")
                    .append("\",\"visibility\":\"").append(visibility[i % 3])
                    .append("\",\"updated_at\":\"2026-07-08T13:43:41Z\",\"counts\":{\"contents\":")
                    .append(i * 13).append("}}");
        }
        return "{\"meta\":{\"total_count\":40,\"has_more_pages\":true},\"data\":[" + data + "]}";
    }

    private static void body(ByteArrayOutputStream out, String json) throws IOException {
        text(out, "HTTP/1.1 200 OK\r\nContent-Length: " + json.length() + "\r\n\r\n" + json);
    }

    private static void text(ByteArrayOutputStream out, String s) throws IOException {
        out.write(s.getBytes());
    }

    static byte[] unhex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return b;
    }
}
