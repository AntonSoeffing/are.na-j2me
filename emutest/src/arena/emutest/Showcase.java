package arena.emutest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Data for the presentation screenshots, served from the JAR's /s folder (made
 * by tools\showcase-data.js): channels, blocks and pictures that look real.
 */
final class Showcase {
    /** Writes the reply to the request if it is one this knows; false otherwise. */
    boolean answer(String request, ByteArrayOutputStream out) throws IOException {
        int end = request.indexOf(" HTTP/");
        if (!request.startsWith("GET ") || end < 0) {
            return false;
        }
        String path = request.substring(4, end);
        String file = null;
        String type = "application/json";
        if (path.startsWith("/v3/me")) {
            file = "me.json";
        } else if (path.startsWith("/v3/users/")) {
            file = "channels.json";
        } else if (path.startsWith("/v3/search?")) {
            file = path.indexOf("&type=Channel&") > 0 ? "network.json" : "search.json";
        } else if (path.startsWith("/v3/blocks/")) {
            file = "connections.json";
        } else if (path.startsWith("/v3/channels/")) {
            String rest = path.substring(13);
            int id = number(rest, 0);
            String after = rest.substring(String.valueOf(id).length());
            if (after.startsWith("/followers")) {
                bytes(out, "application/json", "{\"meta\":{\"total_count\":48},\"data\":[]}".getBytes());
                return true;
            } else if (after.startsWith("/connections")) {
                file = "connections.json";
            } else if (after.startsWith("/contents")) {
                int at = after.indexOf("page=");
                int page = at < 0 ? 1 : number(after, at + 5);
                file = "c" + id + "-p" + page + ".json";
            } else {
                file = "c" + id + ".json";
            }
        } else if (path.startsWith("/ey")) {
            String wanted = FakeAreNa.unbase64(path.substring(1));
            int k = wanted.indexOf("\"key\":\"");
            int w = wanted.indexOf("\"width\":");
            if (k < 0) {
                return false;
            }
            String key = wanted.substring(k + 7, wanted.indexOf('"', k + 7));
            int width = w < 0 ? 240 : number(wanted, w + 8);
            file = key + (width > 130 ? "-l.jpg" : "-s.jpg");
            type = "image/jpeg";
        } else {
            return false;
        }
        byte[] data = resource(file);
        if (data == null) {
            if (!file.endsWith(".json")) {
                return false;
            }
            data = "{\"meta\":{\"total_count\":0,\"has_more_pages\":false},\"data\":[]}".getBytes();
        }
        bytes(out, type, data);
        return true;
    }

    static byte[] resource(String name) throws IOException {
        InputStream in = Showcase.class.getResourceAsStream("/s/" + name);
        if (in == null) {
            return null;
        }
        try {
            ByteArrayOutputStream all = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            for (int n = in.read(chunk); n >= 0; n = in.read(chunk)) {
                all.write(chunk, 0, n);
            }
            return all.toByteArray();
        } finally {
            in.close();
        }
    }

    private static int number(String s, int from) {
        int n = 0;
        for (int i = from; i < s.length() && s.charAt(i) >= '0' && s.charAt(i) <= '9'; i++) {
            n = n * 10 + (s.charAt(i) - '0');
        }
        return n;
    }

    private static void bytes(ByteArrayOutputStream out, String type, byte[] data) throws IOException {
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: " + type + "\r\nContent-Length: " + data.length
                + "\r\n\r\n").getBytes());
        out.write(data);
    }
}
