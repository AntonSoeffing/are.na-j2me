package arena.desktop;

import static arena.desktop.Checks.check;
import static arena.desktop.Checks.equal;

import arena.api.ArenaApi;
import arena.api.Channel;
import arena.api.Timestamp;
import arena.api.User;
import arena.json.JsonReader;
import arena.net.HttpClient;
import arena.store.Account;
import arena.store.ChannelList;
import arena.sync.ChannelSync;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/** Offline checks of JSON, the API replies, stored data and the channel fetch. */
public final class DataTest {
    public static void main(String[] args) throws Exception {
        json();
        badJson();
        timestamps();
        api();
        sync();
        order();
        channelList();
        account();
        System.out.println("data: " + Checks.count + " checks passed");
    }

    /* A reader fed a few bytes at a time. */
    private static JsonReader reader(String text) throws IOException {
        return reader(text.getBytes("UTF-8"));
    }

    private static JsonReader reader(byte[] bytes) {
        final Random random = new Random(bytes.length);
        final InputStream whole = new ByteArrayInputStream(bytes);
        return new JsonReader(new InputStream() {
            public int read() throws IOException {
                return whole.read();
            }

            public int read(byte[] b, int off, int len) throws IOException {
                return whole.read(b, off, Math.min(len, 1 + random.nextInt(9)));
            }
        });
    }

    private static void json() throws IOException {
        JsonReader r = reader("\uFEFF".substring(1) + " { \"a\" : 1 , \"b\":[true,false,null,\"x\",-5,[],{}],"
                + "\"skip\":{\"s\":\"}]\\\"{\",\"n\":[1.5e+3,[\"]\"]]},\"c\":\"é€😀\\u00e9\\ud83d\\ude00\\n\\t\\\\\\/\\\"\","
                + "\"d\":9223372036854775807,\"e\":null,\"f\":\"\",\"g\":1.25}\n ");
        r.beginObject();
        check(r.hasNext(), "has a");
        equal("a", r.nextName(), "name");
        check(r.peek() == JsonReader.NUMBER, "number");
        check(r.nextLong() == 1, "1");
        equal("b", r.nextName(), "name");
        check(r.peek() == JsonReader.ARRAY, "array");
        r.beginArray();
        check(r.nextBoolean(), "true");
        check(r.hasNext() && r.hasNext(), "asking twice is harmless");
        check(r.peek() == JsonReader.BOOLEAN && !r.nextBoolean(), "false");
        r.nextNull();
        equal("x", r.nextString(), "string");
        check(r.nextLong() == -5, "-5");
        r.beginArray();
        check(!r.hasNext(), "empty array");
        r.endArray();
        r.beginObject();
        check(!r.hasNext(), "empty object");
        r.endObject();
        check(!r.hasNext(), "end of b");
        r.endArray();
        equal("skip", r.nextName(), "name");
        r.skipValue();
        equal("c", r.nextName(), "name");
        equal("é€😀é😀\n\t\\/\"", r.nextString(), "unicode and escapes");
        equal("d", r.nextName(), "name");
        check(r.nextLong() == Long.MAX_VALUE, "long");
        equal("e", r.nextName(), "name");
        equal(null, r.nextStringOrNull(), "null string");
        equal("f", r.nextName(), "name");
        equal("", r.nextStringOrNull(), "empty string");
        equal("g", r.nextName(), "name");
        r.skipValue();
        check(!r.hasNext(), "end");
        r.endObject();
        r.expectEnd();

        // A byte order mark is not part of JSON here; broken UTF-8 is replaced.
        r = reader(new byte[] {'[', '"', 'a', (byte) 0xc3, '"', ',', '"', (byte) 0xff, 'b', '"', ']'});
        r.beginArray();
        equal("a\ufffd", r.nextString(), "cut character");
        equal("\ufffdb", r.nextString(), "stray byte");
        r.endArray();

        char[] many = new char[JsonReader.MAX_STRING + 100];
        Arrays.fill(many, 'm');
        r = reader("[\"" + new String(many) + "\",7]");
        r.beginArray();
        check(r.nextString().length() == JsonReader.MAX_STRING, "long string cut off");
        check(r.nextLong() == 7, "and read past");
        r.endArray();
    }

    /* Reads any document with the calls its contents ask for. */
    private static void walk(JsonReader r) throws IOException {
        switch (r.peek()) {
        case JsonReader.OBJECT:
            r.beginObject();
            while (r.hasNext()) {
                r.nextName();
                walk(r);
            }
            r.endObject();
            break;
        case JsonReader.ARRAY:
            r.beginArray();
            while (r.hasNext()) {
                walk(r);
            }
            r.endArray();
            break;
        case JsonReader.STRING:
            r.nextString();
            break;
        case JsonReader.NUMBER:
            r.nextLong();
            break;
        case JsonReader.BOOLEAN:
            r.nextBoolean();
            break;
        default:
            r.nextNull();
        }
    }

    private static void badJson() throws IOException {
        String[] bad = {
            "", "{", "[", "{}}", "[1,]", "[,1]", "[1 2]", "{\"a\":1,}", "{,\"a\":1}", "{\"a\"}",
            "{\"a\":}", "{\"a\" 1}", "{a:1}", "{\"a\":1 \"b\":2}", "[\"x]", "[tru]", "[nul]",
            "[-]", "[1.5]", "[\"\\q\"]", "[\"\\u12g4\"]", "[1]x", "]", "[}", "{]",
        };
        for (String text : bad) {
            JsonReader r = reader(text);
            try {
                walk(r);
                r.expectEnd();
                check(false, "accepted " + text);
            } catch (IOException expected) {
                Checks.count++;
            }
        }
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 100000; i++) {
            deep.append('[');
        }
        try {
            walk(reader(deep.toString()));
            check(false, "deep");
        } catch (IOException expected) {
            Checks.count++;
        }

        // Cut or damaged documents may fail only with an IOException.
        String good = "{\"data\":[{\"id\":12,\"t\":\"é\\n\",\"x\":{\"y\":[true,null]}}],\"m\":false}";
        walk(reader(good));
        byte[] bytes = good.getBytes("UTF-8");
        for (int n = 0; n < bytes.length; n++) {
            JsonReader r = reader(Arrays.copyOf(bytes, n));
            try {
                walk(r);
                r.expectEnd();
                check(false, "accepted " + n + " bytes");
            } catch (IOException expected) {
                Checks.count++;
            }
        }
        Random random = new Random(5);
        for (int i = 0; i < 20000; i++) {
            byte[] b = bytes.clone();
            for (int n = random.nextInt(3); n >= 0; n--) {
                String marks = "{}[],:\"\\ tn0\u0001é";
                b[random.nextInt(b.length)] = (byte) marks.charAt(random.nextInt(marks.length()));
            }
            for (boolean skip : new boolean[] {false, true}) {
                JsonReader r = reader(b);
                try {
                    if (skip) {
                        r.skipValue();
                    } else {
                        walk(r);
                    }
                    r.expectEnd();
                } catch (IOException expected) {
                    // the point is that nothing else is thrown
                }
            }
            Checks.count++;
        }
    }

    private static void timestamps() {
        Random random = new Random(6);
        DateTimeFormatter plain = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");
        DateTimeFormatter fraction = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX");
        for (int i = 0; i < 20000; i++) {
            long seconds = (long) (random.nextDouble() * 4000000000L);
            ZoneOffset zone = i % 3 == 0 ? ZoneOffset.UTC
                    : ZoneOffset.ofTotalSeconds((random.nextInt(105) - 52) * 15 * 60);
            OffsetDateTime time = java.time.Instant.ofEpochSecond(seconds).atOffset(zone);
            String text = time.format(i % 2 == 0 ? plain : fraction);
            check(Timestamp.parse(text) == seconds, "date " + text);
        }
        for (String bad : new String[] {null, "", "2026-07-08", "2026-07-08T13:43:41",
                "2026-13-08T13:43:41Z", "2026-07-08 13:43:41Z", "2026-07-08T13:43:41+0100",
                "2026-07-08T13:43:41.5", "2026-07-08T13:43:41Zx", "abcd-ef-ghTij:kl:mnZ"}) {
            check(Timestamp.parse(bad) == 0, "refused date " + bad);
        }
    }

    // ---- API replies ----

    private static String channel(long id, String type, String title, String visibility) {
        return "{\"id\":" + id + ",\"type\":\"" + type + "\",\"created_at\":\"2020-01-01T00:00:00Z\","
                + "\"updated_at\":\"2026-07-08T13:43:41Z\",\"slug\":\"s-" + id + "\",\"title\":\"" + title
                + "\",\"description\":{\"markdown\":\"# {not} [a] \\\"value\\\"\"},\"state\":\"available\","
                + "\"visibility\":\"" + visibility + "\",\"metadata\":null,"
                + "\"owner\":{\"id\":999,\"type\":\"User\",\"slug\":\"someone\"},"
                + "\"counts\":{\"blocks\":3,\"channels\":1,\"contents\":4,\"collaborators\":0},"
                + "\"can\":{\"add_to\":true},\"collaborators\":[],\"_links\":{}}";
    }

    private static String page(boolean more, int total, String... channels) {
        StringBuilder data = new StringBuilder();
        for (String c : channels) {
            data.append(data.length() > 0 ? "," : "").append(c);
        }
        return "{\"meta\":{\"current_page\":1,\"next_page\":" + (more ? "2" : "null")
                + ",\"total_count\":" + total + ",\"has_more_pages\":" + more + "},\"data\":["
                + data + "]}";
    }

    private static byte[] gzipped(String body) throws IOException {
        byte[] utf = body.getBytes("UTF-8");
        return NetTest.chunked(NetTest.gzip(utf, 6, 0), new Random(utf.length),
                "Content-Encoding: gzip\r\n");
    }

    private static void api() throws IOException {
        ScriptedServer server = new ScriptedServer().connection(
                gzipped("{\"id\":42,\"type\":\"User\",\"name\":\"Zoë\",\"email\":\"a@b.invalid\","
                        + "\"counts\":{\"channels\":2}}"),
                gzipped(page(false, 5, channel(1, "Channel", "Öpen", "public"),
                        channel(2, "Channel", "Closed", "closed"),
                        channel(3, "Channel", "Private", "private"),
                        channel(4, "Channel", "New kind", "secret"),
                        channel(5, "Image", "Not a channel", "public"))));
        ArenaApi api = new ArenaApi(new HttpClient(ArenaApi.HOST, server, 0), "token-for-tests-only");
        User user = api.me();
        check(user.id == 42 && user.name.equals("Zoë"), "me");
        arena.api.ChannelPage page = api.channels(42, 3);
        check(page.channels.size() == 4 && !page.hasMore && page.total == 5, "channels only");
        Channel first = (Channel) page.channels.elementAt(0);
        check(first.id == 1 && first.title.equals("Öpen") && first.slug.equals("s-1")
                && first.visibility == Channel.OPEN && first.contents == 4
                && first.updated == 1783518221L, "fields");
        check(((Channel) page.channels.elementAt(1)).visibility == Channel.CLOSED, "closed");
        check(((Channel) page.channels.elementAt(2)).visibility == Channel.PRIVATE, "private");
        check(((Channel) page.channels.elementAt(3)).visibility == Channel.PRIVATE, "unknown");

        check(server.requests.get(0).startsWith("GET /v3/me HTTP/1.1\r\n"), "me path");
        check(server.requests.get(1).startsWith("GET /v3/users/42/contents?type=Channel"
                + "&per=100&page=3 HTTP/1.1\r\n"), "list path");
        for (String request : server.requests) {
            check(request.contains("\r\nAuthorization: Bearer token-for-tests-only\r\n")
                    && request.contains("\r\nAccept-Encoding: gzip\r\n")
                    && request.endsWith("\r\n\r\n"), "headers");
        }

        for (String bad : new String[] {"{}", "[]", "{\"meta\":{}}", "{\"data\":[]}", "<html>"}) {
            server = new ScriptedServer().connection(NetTest.ok(bad)).connection(NetTest.ok(bad))
                    .connection(NetTest.ok(bad));
            try {
                new ArenaApi(new HttpClient(ArenaApi.HOST, server, 0), "t").channels(1, 1);
                check(false, "accepted " + bad);
            } catch (IOException expected) {
                Checks.count++;
            }
        }
    }

    private static void sync() throws IOException {
        // Three pages, one channel moving between them, one page failing once.
        ScriptedServer server = new ScriptedServer()
                .connection(NetTest.ok(page(true, 4, channel(1, "Channel", "a", "public"),
                                channel(2, "Channel", "b", "public"))),
                        NetTest.reply("HTTP/1.1 200 OK\r\nContent-Length: 500\r\n\r\n{\"data\":["
                                + channel(9, "Channel", "from a broken reply", "public")))
                .connection(NetTest.ok(page(true, 4, channel(2, "Channel", "b", "public"),
                                channel(3, "Channel", "c", "public"))),
                        NetTest.ok(page(false, 4, channel(4, "Channel", "d", "public"))));
        final List<String> progress = new ArrayList<String>();
        ChannelSync.Progress record = new ChannelSync.Progress() {
            public void fetched(int count, int total) {
                progress.add(count + "/" + total);
            }
        };
        ArenaApi api = new ArenaApi(new HttpClient(ArenaApi.HOST, server, 0), "t");
        long before = System.currentTimeMillis();
        ChannelList list = ChannelSync.fetch(api, 42, record);
        StringBuilder titles = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            titles.append(list.get(i).title);
        }
        equal("abcd", titles.toString(), "all pages, no duplicates, nothing from the broken reply");
        equal("[2/4, 3/4, 4/4]", progress.toString(), "progress");
        check(list.synced >= before && !list.isStale(System.currentTimeMillis()), "dated now");
        check(server.dials == 2, "one retry");

        server = new ScriptedServer().connection(
                NetTest.ok(page(true, 2, channel(1, "Channel", "a", "public"))));
        try {
            ChannelSync.fetch(new ArenaApi(new HttpClient(ArenaApi.HOST, server, 0), "t"), 42, record);
            check(false, "half a list");
        } catch (IOException expected) {
            Checks.count++;
        }
    }

    /* The fetched list puts the recently changed first; equal dates keep their order. */
    private static void order() throws IOException {
        Random random = new Random(9);
        for (int round = 0; round < 40; round++) {
            int count = round < 5 ? round : 1 + random.nextInt(99);
            String[] channels = new String[count];
            for (int i = 0; i < count; i++) {
                channels[i] = channel(i + 1, "Channel", "t", "public").replace(
                        "2026-07-08T13:43:41Z",
                        "2026-07-08T13:43:" + (10 + random.nextInt(50)) + "Z");
            }
            ScriptedServer server = new ScriptedServer()
                    .connection(NetTest.ok(page(false, count, channels)));
            ChannelList list = ChannelSync.fetch(
                    new ArenaApi(new HttpClient(ArenaApi.HOST, server, 0), "t"), 1,
                    new ChannelSync.Progress() {
                        public void fetched(int done, int total) {
                        }
                    });
            check(list.size() == count, "all kept");
            for (int i = 1; i < count; i++) {
                Channel a = list.get(i - 1);
                Channel b = list.get(i);
                check(a.updated > b.updated || (a.updated == b.updated && a.id < b.id),
                        "order in round " + round);
            }
        }
    }

    private static void channelList() throws IOException {
        long now = 1796000000000L;
        char[] long1 = new char[1000];
        Arrays.fill(long1, '€');
        ChannelList list = new ChannelList(now, new Channel[] {
            new Channel(6075269, "are.na-j2me-test 😀", "slug", Channel.PRIVATE, 12, 1796000000L),
            new Channel(Long.MAX_VALUE, new String(long1), "", Channel.OPEN, 0, 0),
        });
        byte[] data = list.encode();
        ChannelList back = ChannelList.decode(data);
        check(back.synced == now && back.size() == 2, "size");
        Channel c = back.get(0);
        check(c.id == 6075269 && c.title.equals("are.na-j2me-test 😀") && c.slug.equals("slug")
                && c.visibility == Channel.PRIVATE && c.contents == 12
                && c.updated == 1796000000L, "fields");
        check(back.get(1).title.length() == 200, "long title cut");
        check(ChannelList.decode(new ChannelList(now, new Channel[0]).encode()).size() == 0, "empty");
        check(!list.isStale(now) && !list.isStale(now + ChannelList.MAX_AGE - 1)
                && list.isStale(now + ChannelList.MAX_AGE) && list.isStale(now - 1), "age");
        check(ChannelList.decode(null) == null, "none");
        for (int n = 0; n < data.length; n++) {
            check(ChannelList.decode(Arrays.copyOf(data, n)) == null, "cut at " + n);
        }
        byte[] huge = data.clone();
        huge[9] = 0x7f;
        check(ChannelList.decode(huge) == null, "absurd count");
    }

    private static void account() throws IOException {
        String token = "AbC-123_xyz.456~789+0/=abcdefghijklmnopqrs";
        equal(token, Account.parseToken(token.getBytes()), "plain file");
        equal(token, Account.parseToken(("\u00ef\u00bb\u00bf  " + token + "\r\n\r\n")
                .getBytes("ISO-8859-1")), "with a byte order mark and white space");
        for (String bad : new String[] {"", "short", "two words in this file",
                token + "\n" + token, token + "\u00e9", "line\r\nX-Injected: yes",
                new String(new char[300]).replace('\0', 'a')}) {
            equal(null, Account.parseToken(bad.getBytes("ISO-8859-1")), "refused file " + bad);
        }
        equal(null, Account.parseToken(token.getBytes("UTF-16")), "UTF-16 file");

        byte[] salt = new byte[32];
        new Random(8).nextBytes(salt);
        Account account = new Account(token, 42, "Zoë");
        byte[] data = account.encode(salt, "device-1");
        Account back = Account.decode(data, "device-1");
        check(back.token.equals(token) && back.userId == 42 && back.userName.equals("Zoë"), "round trip");
        check(!new String(data, "ISO-8859-1").contains(token.substring(0, 8)), "token not in the clear");
        equal(null, Account.decode(data, "device-2"), "other phone");
        equal(null, Account.decode(null, "device-1"), "none");
        for (int n = 0; n < data.length; n++) {
            check(Account.decode(Arrays.copyOf(data, n), "device-1") == null, "cut at " + n);
        }
        check(account.token.equals(token), "encoding leaves the object alone");
        equal(token, Account.decode(account.encode(salt, ""), "").token, "no device key");
    }
}
