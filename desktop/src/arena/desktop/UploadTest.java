package arena.desktop;

import static arena.desktop.Checks.check;
import static arena.desktop.Checks.equal;
import static arena.desktop.NetTest.join;
import static arena.desktop.NetTest.ok;
import static arena.desktop.NetTest.reply;

import arena.api.ArenaApi;
import arena.api.Channel;
import arena.api.Upload;
import arena.json.JsonReader;
import arena.json.JsonWriter;
import arena.media.Exif;
import arena.net.ByteBody;
import arena.net.HttpClient;
import arena.net.HttpResponse;
import arena.net.HttpStatusException;
import arena.net.NoConnectionException;
import arena.net.RequestBody;
import arena.net.ResponseHandler;
import arena.net.SendProgress;
import arena.net.UnconfirmedException;
import arena.store.ChannelList;
import arena.store.ChannelPick;
import arena.store.Item;
import arena.store.Keypad;
import arena.store.Outbox;
import arena.store.Recents;
import arena.sync.ChannelCreation;
import arena.sync.Files;
import arena.sync.Uploader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Offline checks of sending: requests with bodies, the outbox, the uploader and picking. */
public final class UploadTest {
    private static final String CRLF = "" + (char) 13 + (char) 10;
    private static final String UPLOAD_URL =
            "https://s3.amazonaws.com/arena_images-temp/uploads/u/p.jpg?X-Amz-Signature=ab%2Fc";
    private static final String UPLOAD_KEY = "uploads/u/p.jpg";

    public static void main(String[] args) throws Exception {
        jsonWriter();
        bodies();
        api();
        keypad();
        picking();
        channels();
        outbox();
        olderOutbox();
        sending();
        recordings();
        files();
        interrupted();
        refusals();
        thread();
        shortOfMemory();
        networkBack();
        survives();
        System.out.println("upload: " + Checks.count + " checks passed");
    }

    // ---- JSON writing ----

    private static void jsonWriter() throws IOException {
        Random random = new Random(21);
        for (int round = 0; round < 500; round++) {
            StringBuilder text = new StringBuilder();
            for (int i = random.nextInt(60); i > 0; i--) {
                int kind = random.nextInt(4);
                if (kind == 0) {
                    text.appendCodePoint(random.nextInt(128));
                } else if (kind == 1) {
                    text.appendCodePoint(128 + random.nextInt(0xd000));
                } else if (kind == 2) {
                    text.appendCodePoint(0x10000 + random.nextInt(0x10000));
                } else {
                    text.append("\"\\\n\r\t/".charAt(random.nextInt(6)));
                }
            }
            String s = text.toString();
            byte[] bytes = new JsonWriter().beginObject().name(s).value(s).name("n")
                    .beginArray().value(-5L).value(7000000000L).beginObject().endObject()
                    .beginArray().endArray().endArray().name("z").value("").endObject().toBytes();
            for (byte b : bytes) {
                check(b >= 32 && b < 127, "plain ASCII");
                Checks.count--;
            }
            JsonReader r = new JsonReader(new ByteArrayInputStream(bytes));
            r.beginObject();
            equal(s, r.nextName(), "name");
            equal(s, r.nextString(), "value");
            r.nextName();
            r.beginArray();
            check(r.nextLong() == -5 && r.nextLong() == 7000000000L, "numbers");
            r.beginObject();
            r.endObject();
            r.beginArray();
            r.endArray();
            r.endArray();
            r.nextName();
            equal("", r.nextString(), "empty");
            r.endObject();
            r.expectEnd();
        }
    }

    // ---- requests with bodies ----

    private static void bodies() throws Exception {
        final byte[] photo = new byte[20000];
        new Random(22).nextBytes(photo);

        // A repeatable upload is sent again, whole, and reports from the start.
        ScriptedServer server = new ScriptedServer().connection(reply("")).connection(ok(""));
        HttpClient http = new HttpClient("s3.amazonaws.com", server, 0);
        final List<Integer> progress = new ArrayList<Integer>();
        http.send("PUT", "/k?s=1", "Content-Type: image/jpeg\r\n", new ByteBody(photo), true,
                new SendProgress() {
                    public void sent(int bytes, int total) {
                        check(total == 20000, "total");
                        Checks.count--;
                        progress.add(bytes);
                    }
                }, new NetTest.Body());
        equal("[0, 4096, 8192, 12288, 16384, 20000, 0, 4096, 8192, 12288, 16384, 20000]",
                progress.toString(), "progress");
        String expected = "PUT /k?s=1 HTTP/1.1\r\nHost: s3.amazonaws.com\r\n"
                + "Content-Type: image/jpeg\r\nContent-Length: 20000\r\n\r\n"
                + new String(photo, "ISO-8859-1");
        check(server.requests.size() == 2 && expected.equals(server.requests.get(0))
                && expected.equals(server.requests.get(1)), "the same request twice");
        equal(5000, server.allowed, "time allowed for the upload to leave");

        // One that must not be repeated is not, once any of it has gone.
        server = new ScriptedServer().connection(reply("")).connection(ok("never"));
        once(server, UnconfirmedException.class);
        check(server.requests.size() == 1 && server.dials == 1, "one try");

        server = new ScriptedServer().connection(
                reply("HTTP/1.1 201 Created\r\nContent-Length: 10\r\n\r\nhal")).connection(ok("x"));
        new HttpClient("api.are.na", server, 0).send("POST", "/v3/blocks", "",
                new ByteBody(new byte[] {1}), false, null, new ResponseHandler() {
                    public void handle(HttpResponse response) {
                    }
                });
        check(server.requests.size() == 1, "a 2xx counts even if its body is cut off");

        byte[] broken = reply("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n");
        server = new ScriptedServer().connection(broken).connection(ok("x"));
        once(server, HttpStatusException.class);
        check(server.requests.size() == 1, "5xx not repeated");

        // A stale connection does not excuse it either.
        server = new ScriptedServer().connection(ok("first")).connection(ok("x"));
        http = new HttpClient("api.are.na", server, 0);
        http.get("/a", "", new NetTest.Body());
        try {
            http.send("POST", "/b", "", new ByteBody(new byte[] {1}), false, null,
                    new NetTest.Body());
            check(false, "stale connection");
        } catch (UnconfirmedException e) {
            check(server.dials == 1, "not tried on a new one");
        }

        // While nothing has gone, trying again is safe.
        server = new ScriptedServer();
        once(server, NoConnectionException.class);
        check(server.dials == HttpClient.ATTEMPTS && server.requests.isEmpty(), "dials retried");

        // open() makes the connection the next request uses.
        server = new ScriptedServer().connection(ok("a"));
        http = new HttpClient("api.are.na", server, 0);
        check(!http.isOpen(), "closed at first");
        http.open();
        check(http.isOpen() && server.dials == 1 && http.idleTime() < 1000, "opened");
        http.get("/a", "", new NetTest.Body());
        check(server.dials == 1, "used");
        http.close();
        check(!http.isOpen(), "closed");
    }

    private static void once(ScriptedServer server, Class<?> failure) {
        try {
            new HttpClient("api.are.na", server, 0).send("POST", "/v3/blocks", "",
                    new ByteBody(new byte[] {'{', '}'}), false, null, new NetTest.Body());
            check(false, "should have failed");
        } catch (IOException e) {
            check(e.getClass() == failure, "failed with " + e);
        }
    }

    // ---- the API's upload calls ----

    private static void api() throws Exception {
        ScriptedServer server = new ScriptedServer().connection(
                created(presignJson()), created("{\"id\":1,\"type\":\"Text\"}"),
                ok(contents("other", "m1")), ok(contents("other")), ok("{\"error\":1}"));
        ArenaApi api = new ArenaApi(new HttpClient(ArenaApi.HOST, server, 0), "tok");
        Upload upload = api.presign("a \"b\".jpg", "image/jpeg");
        equal("s3.amazonaws.com", upload.host(), "upload host");
        equal("/arena_images-temp/uploads/u/p.jpg?X-Amz-Signature=ab%2Fc", upload.path(), "path");
        equal("https://s3.amazonaws.com/arena_images-temp/uploads/u/p.jpg", upload.blockValue(),
                "block value");
        equal("{\"files\":[{\"filename\":\"a \\\"b\\\".jpg\",\"content_type\":\"image/jpeg\"}]}",
                body(server.requests.get(0)), "presign body");

        api.createBlock("hi\né", "T", "", "m1", new long[] {5, 6});
        String request = server.requests.get(1);
        check(request.startsWith("POST /v3/blocks HTTP/1.1\r\n")
                && request.contains("Authorization: Bearer tok\r\n")
                && request.contains("Content-Type: application/json\r\n"), "create request");
        equal("{\"value\":\"hi\\n\\u00e9\",\"title\":\"T\",\"metadata\":{\"arena_j2me\":\"m1\"},"
                + "\"channels\":[{\"id\":5},{\"id\":6}]}", body(request), "create body");

        check(api.hasBlock(5, "m1"), "mark found");
        check(!api.hasBlock(5, "m1"), "mark absent");
        check(server.requests.get(2).startsWith(
                "GET /v3/channels/5/contents?per=40&sort=created_at_desc "), "newest first");
        try {
            api.hasBlock(5, "m1");
            check(false, "no contents");
        } catch (IOException expected) {
            Checks.count++;
        }

        String[] bad = {"http://s3.amazonaws.com/k", "https://s3.amazonaws.com",
            "https:///k", "https://user@evil.example/k", "https://s3.amazonaws.com:8443/k",
            "https://s3.amazonaws.com/a b", "https://s3.amazonaws.com/a\r\nX: y"};
        for (String url : bad) {
            try {
                new Upload(url, "k").path();
                check(false, "accepted " + url);
            } catch (IOException expected) {
                Checks.count++;
            }
        }
    }

    // ---- making a channel ----

    private static void channels() throws Exception {
        ScriptedServer server = new ScriptedServer().connection(created(channel(77, "mk")));
        HttpClient http = new HttpClient(ArenaApi.HOST, server, 0);
        ChannelCreation creation = new ChannelCreation("New one", Channel.PRIVATE, "mk");
        Channel made = creation.run(http, "tok", 42);
        check(made.id == 77 && made.title.equals("T77") && made.visibility == Channel.CLOSED,
                "made");
        check(server.requests.size() == 1
                && server.requests.get(0).startsWith("POST /v3/channels HTTP/1.1"), "one request");
        equal(quoted("{'title':'New one','visibility':'private','metadata':{'arena_j2me':'mk'}}"),
                body(server.requests.get(0)), "channel body");
        String[] names = {"public", "closed", "private"};
        for (int i = 0; i < names.length; i++) {
            server = new ScriptedServer().connection(created(channel(1, "x")));
            new ChannelCreation("t", i, "x").run(
                    new HttpClient(ArenaApi.HOST, server, 0), "tok", 42);
            check(body(server.requests.get(0)).contains(names[i]), names[i]);
        }

        // A lost reply: the next try looks through all pages and finds it.
        server = new ScriptedServer().connection(reply(""));
        creation = new ChannelCreation("n", Channel.OPEN, "mk");
        fails(creation, server, UnconfirmedException.class);
        server = new ScriptedServer().connection(
                ok(page(true, channel(1, "other"))), ok(page(false, channel(2, "mk"))));
        made = creation.run(new HttpClient(ArenaApi.HOST, server, 0), "tok", 42);
        check(made.id == 2 && server.requests.size() == 2
                && server.requests.get(1).startsWith(
                        "GET /v3/users/42/contents?type=Channel&per=100&page=2 "), "found");

        // Not there, so it is asked for again.
        creation = new ChannelCreation("n", Channel.OPEN, "mk");
        fails(creation, new ScriptedServer().connection(
                reply("HTTP/1.1 502 Bad Gateway" + CRLF + "Content-Length: 0" + CRLF + CRLF)),
                HttpStatusException.class);
        server = new ScriptedServer().connection(
                ok(page(false, channel(1, "other"))), created(channel(3, "mk")));
        made = creation.run(new HttpClient(ArenaApi.HOST, server, 0), "tok", 42);
        check(made.id == 3 && server.requests.size() == 2, "made after looking");

        // Refused, or never sent: nothing to look for.
        creation = new ChannelCreation("n", Channel.OPEN, "mk");
        fails(creation, new ScriptedServer().connection(error(422)), HttpStatusException.class);
        fails(creation, new ScriptedServer(), NoConnectionException.class);
        server = new ScriptedServer().connection(created(channel(4, "mk")));
        creation.run(new HttpClient(ArenaApi.HOST, server, 0), "tok", 42);
        check(server.requests.size() == 1, "asked at once");

        // Without a known user it is asked for first.
        server = new ScriptedServer().connection(
                ok(quoted("{'id':42,'name':'n'}")), created(channel(5, "mk")));
        new ChannelCreation("n", Channel.OPEN, "mk")
                .run(new HttpClient(ArenaApi.HOST, server, 0), "tok", 0);
        check(server.requests.get(0).startsWith("GET /v3/me "), "user first");

        // The cached list and the recent ones take it up.
        Channel a = new Channel(1, "a", "", Channel.OPEN, 0, 0);
        Channel bee = new Channel(2, "b", "", Channel.OPEN, 0, 0);
        ChannelList list = new ChannelList(9, new Channel[] {a, bee});
        ChannelList more = list.with(new Channel(3, "c", "", Channel.OPEN, 0, 0));
        check(more.size() == 3 && more.get(0).id == 3 && more.synced == 9 && list.size() == 2,
                "added first");
        check(more.with(bee).size() == 3 && more.with(bee).get(0) == bee, "not twice");
        Recents recents = Recents.decode(null).after(new long[] {1, 2}).touched(3);
        check(Arrays.equals(recents.last, new long[] {1, 2})
                && Arrays.equals(recents.used, new long[] {3, 1, 2}), "touched");
        ChannelPick pick = new ChannelPick(more, recents, recents.last);
        check(pick.find(3) == 0 && !pick.isMarked(0) && pick.find(9) == -1, "found in the pick");
    }

    private static void fails(ChannelCreation creation, ScriptedServer server, Class<?> failure) {
        try {
            creation.run(new HttpClient(ArenaApi.HOST, server, 0), "tok", 42);
            check(false, "should have failed");
        } catch (IOException e) {
            check(e.getClass() == failure, "failed with " + e);
        }
    }

    private static String channel(long id, String mark) {
        return quoted("{'id':" + id + ",'type':'Channel','title':'T" + id
                + "','visibility':'closed','metadata':{'arena_j2me':'" + mark
                + "'},'counts':{'contents':0}}");
    }

    private static String page(boolean more, String channel) {
        return quoted("{'meta':{'has_more_pages':" + more + "},'data':[") + channel + "]}";
    }

    private static String quoted(String json) {
        return json.replace('\'', '"');
    }

    // ---- digit search and picking ----

    private static void keypad() {
        equal("273 62 5", Keypad.keys("Are.na-j"), "keys");
        equal("26 2 7 3 8", Keypad.keys("Än a,ß'é!8").substring(0, 10), "marks");
        String title = Keypad.keys("Reading list: Zürich 2024");
        String[] found = {"", "7", "73", "732", "5478", "9874", "987424", "2024",
            "73234645478", "54789"};
        for (String typed : found) {
            check(Keypad.matches(title, typed), "finds " + typed);
        }
        String[] absent = {"3", "47", "874", "024", "5479", "732346454789874243"};
        for (String typed : absent) {
            check(!Keypad.matches(title, typed), "does not find " + typed);
        }
        check(!Keypad.matches(Keypad.keys(""), "2"), "empty title");
        check(!Keypad.matches(Keypad.keys("Ж ✓"), "2"), "other scripts");
    }

    private static void picking() throws Exception {
        String[] titles = {"delta", "Alpha", "charlie", "bravo", "Echo"};
        Channel[] channels = new Channel[30];
        for (int i = 0; i < channels.length; i++) {
            String title = i < titles.length ? titles[i] : "z" + (100 + i);
            channels[i] = new Channel(i + 1, title, "", Channel.OPEN, 0, 0);
        }
        ChannelList list = new ChannelList(0, channels);
        Recents none = Recents.decode(null);
        check(none.last.length == 0 && none.used.length == 0, "nothing recent");
        ChannelPick pick = new ChannelPick(list, none, new long[0]);
        equal("Alpha bravo charlie delta Echo", names(pick, 5), "by name");
        check(!pick.startsRest(0), "no recent part");

        Recents recents = none.after(new long[] {4, 99}).after(new long[] {1, 3});
        check(Arrays.equals(recents.last, new long[] {1, 3}), "last");
        check(Arrays.equals(recents.used, new long[] {1, 3, 4, 99}), "used");
        Recents read = Recents.decode(recents.encode());
        check(Arrays.equals(read.last, recents.last) && Arrays.equals(read.used, recents.used),
                "stored");
        Recents many = recents.after(new long[] {10, 11, 12, 13, 14, 15, 16, 17, 18, 19});
        check(many.last.length == 10 && many.used.length == Recents.KEPT, "capped");
        check(Recents.decode(new byte[] {1, 99}).used.length == 0, "damaged");

        pick = new ChannelPick(list, recents, recents.last);
        equal("delta charlie bravo Alpha Echo", names(pick, 5), "recent first");
        check(pick.startsRest(3) && !pick.startsRest(2) && !pick.startsRest(4), "divider");
        check(pick.markedCount() == 2 && pick.isMarked(0) && pick.isMarked(1)
                && !pick.isMarked(2), "preselected");
        pick.search("2");
        equal("charlie bravo Alpha", names(pick, pick.size()), "searched");
        check(pick.startsRest(2), "divider in a search");
        check(pick.toggle(2), "mark");
        check(Arrays.equals(pick.markedIds(), new long[] {1, 3, 2}), "hidden marks kept");
        pick.search("38");
        check(pick.size() == 0 && pick.markedCount() == 3, "nothing found");
        pick.search("");
        check(pick.size() == 30, "all again");
        pick.clearMarks();
        check(pick.markedCount() == 0 && pick.markedIds().length == 0, "cleared");
        for (int i = 0; i < ChannelPick.MAX; i++) {
            check(pick.toggle(i), "mark " + i);
        }
        check(!pick.toggle(20) && !pick.isMarked(20), "no 21st");
        check(pick.toggle(0) && pick.toggle(20), "room after unmarking");

        pick = new ChannelPick(null, recents, recents.last);
        check(pick.size() == 0 && pick.markedCount() == 0, "no list");
    }

    private static String names(ChannelPick pick, int count) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < count; i++) {
            s.append(i > 0 ? " " : "").append(pick.get(i).title);
        }
        return s.toString();
    }

    // ---- outbox ----

    private static void outbox() throws Exception {
        MemoryStore items = new MemoryStore();
        MemoryStore media = new MemoryStore();
        Outbox box = new Outbox(items, media);
        box.load();
        String longText = new String(new char[40000]).replace('\0', '一') + "🙂";
        Item note = box.add("m1", 100, longText, null);
        Item photo = box.add("m2", 200, "", new byte[] {1, 2, 3});
        check(note.state == Item.DRAFT && note.kind == Item.NOTE && photo.kind == Item.PHOTO
                && photo.size == 3, "added");
        check(box.next() == null, "drafts are not sent");
        box.queue(photo, new long[] {7, 8});
        photo.title = "title";
        photo.description = "about";
        photo.uploadUrl = UPLOAD_URL;
        photo.uploadKey = UPLOAD_KEY;
        photo.presigned = 12345;
        photo.uploaded = true;
        photo.maybeSent = true;
        photo.attempts = 2;
        photo.problem = "why";
        box.save(photo);

        box = new Outbox(items, media);
        box.load();
        Item[] all = box.all();
        check(all.length == 2 && all[0].id == photo.id, "newest first");
        Item read = all[0];
        check(read.state == Item.QUEUED && read.mark.equals("m2") && read.created == 200
                && read.title.equals("title") && read.description.equals("about")
                && Arrays.equals(read.channels, new long[] {7, 8})
                && read.uploadUrl.equals(UPLOAD_URL) && read.uploadKey.equals(UPLOAD_KEY)
                && read.presigned == 12345 && read.uploaded && read.maybeSent
                && read.attempts == 2 && read.problem.equals("why") && read.size == 3, "read back");
        equal(longText, all[1].text, "long note");
        check(Arrays.equals(box.media(read), new byte[] {1, 2, 3}), "photo");

        // The one tried least goes first; among those, the one queued last.
        box.queue(all[1], new long[] {7});
        check(box.next() == all[1], "fewest tries");
        read.attempts = 0;
        check(box.next() == all[1], "queued last");
        box.retry(read);
        check(box.next() == read, "tried again, so ahead");
        box.queue(all[1], new long[] {7});
        check(box.next() == all[1] && all[1].queued > read.queued, "and the other way");

        check(box.count(Item.QUEUED) == 2 && box.count(Item.DRAFT) == 0, "counts");
        box.retry(read);
        check(read.attempts == 0 && read.problem.length() == 0 && read.maybeSent,
                "retry keeps the doubt");

        box.remove(read);
        box.save(read);
        box.remove(read);
        check(items.entries.size() == 1 && media.entries.isEmpty() && read.removed, "removed");

        // What has just been captured goes ahead of what waits; pictures queued
        // together go in the order they were made, also after a restart.
        MemoryStore line = new MemoryStore();
        MemoryStore kept = new MemoryStore();
        Outbox waiting = new Outbox(line, kept);
        Item old = waiting.add("o", 1, "old", null);
        waiting.queue(old, new long[] {1});
        Item[] pictures = {waiting.addFile("a", 2, "file:///a.jpg", 1, 0),
            waiting.addFile("b", 3, "file:///b.jpg", 1, 0),
            waiting.addFile("c", 4, "file:///c.jpg", 1, 0)};
        waiting.queue(pictures, new long[] {1, 2});
        check(pictures[0].queued == pictures[2].queued && pictures[0].queued > old.queued,
                "one turn");
        Item latest = waiting.add("n", 5, "new", null);
        waiting.queue(latest, new long[] {1});
        waiting = new Outbox(line, kept);
        waiting.load();
        String order = "";
        for (Item next = waiting.next(); next != null; next = waiting.next()) {
            order += next.mark;
            waiting.remove(next);
        }
        equal("nabco", order, "newest first, each batch in order");

        // An empty outbox gives the photos' store back.
        Outbox one = new Outbox(new MemoryStore(), kept);
        kept.add(new byte[] {1});
        Item photo2 = one.add("p", 1, "", new byte[] {2});
        one.remove(photo2);
        check(kept.entries.isEmpty(), "store emptied");

        // A photo without a description is cleared away.
        media.add(new byte[] {9});
        new Outbox(items, media).load();
        check(media.entries.isEmpty(), "orphan removed");
        // Unless something could not be read, which it might belong to.
        media.add(new byte[] {9});
        items.add(new byte[] {77, 1});
        box = new Outbox(items, media);
        box.load();
        check(media.entries.size() == 1 && box.all().length == 1, "kept when in doubt");

        // A list that could not be read is empty, but the photos of what is in it are not
        // to be given up with the last of what is new.
        MemoryStore drafts = new MemoryStore();
        MemoryStore photos = new MemoryStore();
        Outbox earlier = new Outbox(drafts, photos);
        earlier.add("d1", 1, "", new byte[] {1});
        earlier.add("d2", 2, "", new byte[] {2});
        drafts.unreadable = true;
        Outbox unread = new Outbox(drafts, photos);
        try {
            unread.load();
            check(false, "unreadable");
        } catch (IOException e) {
            check(true, "unreadable");
        }
        drafts.unreadable = false;
        Item fresh = unread.add("d3", 3, "", new byte[] {3});
        unread.remove(fresh);
        equal(2, photos.entries.size(), "older photos kept");
        Outbox reread = new Outbox(drafts, photos);
        reread.load();
        equal(2, reread.all().length, "older drafts still there");

        // No half captures when the phone is full.
        items.full = true;
        int before = media.entries.size();
        try {
            box.add("m3", 1, "", new byte[] {1});
            check(false, "full");
        } catch (IOException e) {
            check(media.entries.size() == before && box.all().length == 1, "nothing left over");
        }
    }

    /* An item as version 0.3 stored it, which must survive an update. */
    private static void olderOutbox() throws Exception {
        MemoryStore items = new MemoryStore();
        MemoryStore media = new MemoryStore();
        int photo = media.add(new byte[] {4, 5});
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(1);
        out.writeByte(Item.PHOTO);
        out.writeByte(Item.QUEUED);
        out.writeUTF("old");
        out.writeLong(77);
        for (String s : new String[] {"", "A title", ""}) {
            out.writeInt(s.length());
            out.writeChars(s);
        }
        out.writeByte(1);
        out.writeLong(9);
        out.writeInt(photo);
        out.writeInt(2);
        out.writeUTF("");
        out.writeUTF("");
        out.writeLong(0);
        out.writeBoolean(false);
        out.writeBoolean(false);
        out.writeInt(1);
        out.writeInt(0);
        items.add(bytes.toByteArray());
        Outbox box = new Outbox(items, media);
        box.load();
        Item read = box.all()[0];
        check(read.mark.equals("old") && read.title.equals("A title") && read.channels[0] == 9
                && read.attempts == 1 && read.file.length() == 0
                && Arrays.equals(box.media(read), new byte[] {4, 5}), "item of 0.3");
        box.save(read);
        box = new Outbox(items, media);
        box.load();
        check(box.all().length == 1 && box.all()[0].mark.equals("old"), "stored anew");

        byte[] now = items.get(box.all()[0].id);
        byte[] before = Arrays.copyOf(now, now.length - 1);
        before[0] = 2;
        items.set(box.all()[0].id, before);
        box = new Outbox(items, media);
        box.load();
        check(box.all().length == 1 && box.all()[0].mark.equals("old")
                && box.all()[0].turn == 0, "item of 0.4.0");
    }

    private static void recordings() throws Exception {
        Rig rig = new Rig();
        rig.server.connection(created(presignJson()), created("{}")).connection(ok(""));
        Item voice = rig.box.addVoice("mk", System.currentTimeMillis(), new byte[] {1, 2, 3});
        check(voice.kind == Item.VOICE && voice.size == 3 && rig.stored().kind == Item.VOICE,
                "recording kept");
        rig.box.queue(voice, new long[] {5});
        rig.uploader.sendNext();
        check(rig.box.all().length == 0 && rig.media.entries.isEmpty(), "recording sent");
        check(rig.server.requests.get(0).matches("(?s).*\"filename\":\"W910i-20[0-9]{6}-[0-9]{6}"
                + "[.]wav\",\"content_type\":\"audio/wav\".*"), "name and type");
        check(rig.server.requests.get(1).contains("Content-Type: audio/wav\r\n"), "type of PUT");
    }

    /** Files by URL; a URL that is not listed is not there. */
    private static final class MemoryFiles implements Files {
        final Map<String, byte[]> contents = new HashMap<String, byte[]>();
        int opened;
        boolean refuse;
        boolean broken;

        public RequestBody body(String url) throws IOException {
            if (refuse) {
                throw new SecurityException();
            }
            final byte[] bytes = contents.get(url);
            return bytes == null ? null : new RequestBody() {
                public int length() {
                    return bytes.length;
                }

                public InputStream open() throws IOException {
                    opened++;
                    if (broken) {
                        throw new IOException("Card removed");
                    }
                    return new ByteArrayInputStream(bytes);
                }
            };
        }
    }

    private static void files() throws Exception {
        String url = "file:///e:/DCIM/100MSDCF/DSC00012.JPG";
        byte[] bytes = new byte[30000];
        new Random(24).nextBytes(bytes);

        // Sent from where it is, under its own name, again after a lost try.
        Rig rig = new Rig();
        MemoryFiles files = new MemoryFiles();
        files.contents.put(url, bytes);
        rig.uploader.setFiles(files);
        rig.server.connection(created(presignJson()), created("{}"))
                .connection(reply("")).connection(ok(""));
        Item item = rig.box.addFile("mk", 1, url, bytes.length, 0);
        check(item.kind == Item.FILE && rig.media.entries.isEmpty()
                && rig.stored().file.equals(url) && rig.stored().size == 30000, "only the URL");
        rig.box.queue(item, new long[] {5});
        rig.uploader.sendNext();
        check(rig.box.all().length == 0 && files.opened == 2, "sent, read once for each try");
        check(rig.server.requests.get(0).contains(
                "\"filename\":\"DSC00012.JPG\",\"content_type\":\"image/jpeg\""), "own name");
        check(Arrays.equals(body(rig.server.requests.get(2)).getBytes("ISO-8859-1"), bytes),
                "the file");
        check(files.contents.containsKey(url), "the file stays");

        // The type follows the name.
        rig = new Rig();
        files.contents.put("file:///c:/pictures/a.png", new byte[] {1});
        rig.uploader.setFiles(files);
        rig.server.connection(created(presignJson()), created("{}")).connection(ok(""));
        rig.box.queue(rig.box.addFile("mk", 1, "file:///c:/pictures/a.png", 1, 0), new long[] {5});
        rig.uploader.sendNext();
        check(rig.server.requests.get(1).contains("Content-Type: image/png\r\n"), "png");

        // A turned picture says so on the way; the file is as it was.
        byte[] jpeg = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xda, 0, 2, 7,
            (byte) 0xff, (byte) 0xd9};
        files.contents.put("file:///c:/camera/t.jpg", jpeg.clone());
        rig = new Rig();
        rig.uploader.setFiles(files);
        rig.server.connection(created(presignJson()), created("{}")).connection(ok(""));
        item = rig.box.addFile("mk", 1, "file:///c:/camera/t.jpg", jpeg.length, 1);
        check(rig.stored().turn == 1, "turn kept");
        rig.box.queue(item, new long[] {5});
        rig.uploader.sendNext();
        byte[] sent = body(rig.server.requests.get(1)).getBytes("ISO-8859-1");
        check(rig.box.all().length == 0 && sent.length == jpeg.length + 36
                && Exif.read(new ByteArrayInputStream(sent)).orientation == 6, "turned");
        check(Arrays.equals(files.contents.get("file:///c:/camera/t.jpg"), jpeg), "file kept");

        // A video goes up as it is, told as MP4 under its own name.
        rig = new Rig();
        rig.uploader.setFiles(files);
        String clip = "file:///c:/videos/MOV00001.3gp";
        byte[] frames = new byte[3000];
        for (int i = 0; i < frames.length; i++) {
            frames[i] = (byte) i;
        }
        files.contents.put(clip, frames);
        rig.server.connection(created(presignJson()), created("{}")).connection(ok(""));
        item = rig.box.addFile("mk", 1, clip, frames.length, 0);
        rig.box.queue(item, new long[] {5});
        rig.uploader.sendNext();
        check(rig.box.all().length == 0, "video sent");
        check(rig.server.requests.get(0).indexOf("\"filename\":\"MOV00001.3gp\"") > 0
                && rig.server.requests.get(0).indexOf("\"content_type\":\"video/mp4\"") > 0,
                "video presigned: " + rig.server.requests.get(0));
        check(rig.server.requests.get(1).indexOf("\r\nContent-Type: video/mp4\r\n") > 0,
                "video put as MP4");

        // One that cannot be turned fails.
        rig = new Rig();
        rig.uploader.setFiles(files);
        item = rig.box.addFile("mk", 1, "file:///c:/pictures/a.png", 1, 2);
        rig.box.queue(item, new long[] {5});
        rig.uploader.sendNext();
        check(item.state == Item.FAILED && item.problem.indexOf("turned") >= 0
                && rig.server.dials == 0, "cannot turn");

        // Gone, refused or of an unknown kind: failed, with nothing asked of the server.
        String[] why = {"no longer", "not allowed", "kind of file"};
        for (int i = 0; i < why.length; i++) {
            rig = new Rig();
            MemoryFiles other = new MemoryFiles();
            other.refuse = i == 1;
            rig.uploader.setFiles(other);
            Item bad = rig.box.addFile("mk", 1, i == 2 ? "file:///c:/a.amr" : url, 5, 0);
            rig.box.queue(bad, new long[] {5});
            rig.uploader.sendNext();
            check(bad.state == Item.FAILED && bad.problem.indexOf(why[i]) >= 0
                    && rig.server.dials == 0, why[i] + ": " + bad.problem);
        }

        // Unreadable for now: it waits.
        rig = new Rig();
        files.broken = true;
        rig.uploader.setFiles(files);
        rig.server.connection(created(presignJson())).connection(ok("")).connection(ok(""))
                .connection(ok(""));
        item = rig.box.addFile("mk", 1, url, bytes.length, 0);
        rig.box.queue(item, new long[] {5});
        rig.uploader.sendNext();
        check(item.state == Item.QUEUED && item.problem.equals("Card removed"), "kept");

        // An upload too old to use is made again from the file.
        rig = new Rig();
        files.broken = false;
        rig.uploader.setFiles(files);
        item = rig.box.addFile("mk", 1, url, bytes.length, 0);
        item.uploadUrl = UPLOAD_URL;
        item.uploadKey = UPLOAD_KEY;
        item.uploaded = true;
        item.presigned = System.currentTimeMillis() - 56 * 60 * 1000;
        rig.box.queue(item, new long[] {5});
        rig.server.connection(created(presignJson()), created("{}")).connection(ok(""));
        rig.uploader.sendNext();
        check(rig.box.all().length == 0 && count(rig.lines(), "PUT ") == 1, "old upload");

        // Uploaded already: the file is not needed any more.
        rig = new Rig();
        rig.uploader.setFiles(new MemoryFiles());
        item = rig.box.addFile("mk", 1, url, 5, 0);
        item.uploadUrl = UPLOAD_URL;
        item.uploadKey = UPLOAD_KEY;
        item.uploaded = true;
        item.presigned = System.currentTimeMillis();
        rig.box.queue(item, new long[] {5});
        rig.server.connection(created("{}"));
        rig.uploader.sendNext();
        check(rig.box.all().length == 0, "block only");
    }

    // ---- uploader ----

    /** An outbox and an uploader over a scripted network. */
    private static final class Rig {
        final MemoryStore items = new MemoryStore();
        final MemoryStore media = new MemoryStore();
        final Outbox box = new Outbox(items, media);
        final ScriptedServer server = new ScriptedServer();
        String token = "tok";
        final Uploader uploader = new Uploader(box, server, new Uploader.Source() {
            public String token() {
                return token;
            }
        }, 0);

        Item note() throws IOException {
            Item item = box.add("mk", System.currentTimeMillis(), "hello", null);
            box.queue(item, new long[] {5});
            return item;
        }

        Item photo(byte[] bytes) throws IOException {
            Item item = box.add("mk", System.currentTimeMillis(), "", bytes);
            box.queue(item, new long[] {5});
            return item;
        }

        /* What a new run of the app would find. */
        Item stored() throws IOException {
            Outbox again = new Outbox(items, media);
            again.load();
            return again.all().length == 0 ? null : again.all()[0];
        }

        List<String> lines() {
            List<String> lines = new ArrayList<String>();
            for (String request : server.requests) {
                lines.add(request.substring(0, request.indexOf(' ', request.indexOf(' ') + 1)));
            }
            return lines;
        }
    }

    private static void sending() throws Exception {
        Rig rig = new Rig();
        check(!rig.uploader.sendNext(), "nothing to send");
        rig.server.connection(created("{}"), created("{}"));
        rig.note();
        rig.note();
        check(rig.uploader.sendNext() && rig.uploader.sendNext() && !rig.uploader.sendNext(),
                "two notes");
        check(rig.box.all().length == 0 && rig.items.entries.isEmpty()
                && rig.uploader.sentCount() == 2 && rig.server.dials == 1, "sent on one connection");
        check(rig.uploader.sending() == null && rig.uploader.problem() == null, "idle");

        // A photo: address, file, block.
        byte[] bytes = new byte[9000];
        new Random(23).nextBytes(bytes);
        rig = new Rig();
        rig.server.connection(created(presignJson()), created("{}")).connection(ok(""));
        rig.photo(bytes);
        rig.uploader.sendNext();
        equal("[POST /v3/uploads/presign, PUT /arena_images-temp/uploads/u/p.jpg?"
                + "X-Amz-Signature=ab%2Fc, POST /v3/blocks]", rig.lines().toString(), "steps");
        equal("[api.are.na, s3.amazonaws.com]", rig.server.hosts.toString(), "hosts");
        String put = rig.server.requests.get(1);
        check(put.contains("Content-Type: image/jpeg\r\n") && !put.contains("Authorization")
                && !put.contains("tok\r\n"), "no token for the upload server");
        check(Arrays.equals(body(put).getBytes("ISO-8859-1"), bytes), "the photo");
        check(rig.server.requests.get(2).contains(
                "\"value\":\"https://s3.amazonaws.com/arena_images-temp/uploads/u/p.jpg\""),
                "block from the upload");
        check(rig.box.all().length == 0 && rig.media.entries.isEmpty(), "photo cleared");

        check(rig.server.requests.get(0).matches(
                "(?s).*\"filename\":\"W910i-20[0-9]{6}-[0-9]{6}[.]jpg\".*"), "file name");

        // No token: nothing happens.
        rig = new Rig();
        rig.token = null;
        rig.note();
        check(!rig.uploader.sendNext() && rig.server.dials == 0, "no token");
    }

    private static void interrupted() throws Exception {
        // The reply to the creation is lost. The block turns out to be there.
        Rig rig = new Rig();
        rig.server.connection(reply("")).connection(ok(contents("mk")));
        rig.note();
        rig.uploader.sendNext();
        Item left = rig.stored();
        check(left != null && left.maybeSent && left.state == Item.QUEUED && left.attempts == 1
                && left.problem.startsWith("No reply"), "kept, in doubt");
        check(rig.uploader.retryIn() > 0, "a pause");
        rig.uploader.sendNext();
        check(rig.box.all().length == 0 && rig.uploader.sentCount() == 1, "found, so done");
        equal("[POST /v3/blocks, GET /v3/channels/5/contents?per=40&sort=created_at_desc]",
                rig.lines().toString(), "looked, not asked twice");

        // It turns out not to be there, so it is asked for again.
        rig = new Rig();
        rig.server.connection(reply("")).connection(ok(contents("x")), created("{}"));
        rig.note();
        rig.uploader.sendNext();
        rig.uploader.sendNext();
        check(rig.box.all().length == 0 && rig.server.requests.size() == 3, "sent again");

        // No answer to the question either: still in doubt, still not posted.
        rig = new Rig();
        rig.server.connection(reply(""));
        rig.note();
        rig.uploader.sendNext();
        rig.uploader.sendNext();
        check(rig.stored().maybeSent && rig.server.requests.size() == 1, "waits");

        // Server errors on creation leave the doubt as well.
        rig = new Rig();
        rig.server.connection(reply("HTTP/1.1 500 Oops\r\nContent-Length: 0\r\n\r\n"));
        rig.note();
        rig.uploader.sendNext();
        check(rig.stored().maybeSent && rig.stored().state == Item.QUEUED, "500");

        // Nothing sent, no doubt.
        rig = new Rig();
        rig.note();
        rig.uploader.sendNext();
        check(!rig.stored().maybeSent && rig.stored().attempts == 1, "no connection");

        // A lost upload is repeated with the address already given.
        rig = new Rig();
        rig.server.connection(created(presignJson()), created("{}"))
                .connection(reply("")).connection(reply("")).connection(reply(""));
        rig.photo(new byte[] {1, 2});
        rig.uploader.sendNext();
        check(!rig.stored().uploaded && rig.stored().uploadKey.equals(UPLOAD_KEY), "address kept");
        // The block is asked for on the connection that is still open.
        rig.server.connection(ok(""));
        rig.uploader.sendNext();
        check(rig.box.all().length == 0 && count(rig.lines(), "POST /v3/uploads/presign") == 1,
                "one address");

        // After the upload, only the block is left to do.
        rig = new Rig();
        rig.server.connection(created(presignJson())).connection(ok(""));
        Item photo = rig.photo(new byte[] {1, 2});
        rig.uploader.sendNext();
        check(rig.stored().uploaded, "upload remembered");
        rig.server.connection(ok(contents()), created("{}"));
        rig.uploader.sendNext();
        check(rig.box.all().length == 0 && rig.media.entries.isEmpty(), "finished");
        check(count(rig.lines(), "PUT ") == 1, "not uploaded again");

        // An old address is not used.
        rig = new Rig();
        photo = rig.photo(new byte[] {1, 2});
        photo.uploadUrl = UPLOAD_URL;
        photo.uploadKey = UPLOAD_KEY;
        photo.uploaded = true;
        photo.presigned = System.currentTimeMillis() - 56 * 60 * 1000;
        rig.server.connection(created(presignJson()), created("{}")).connection(ok(""));
        rig.uploader.sendNext();
        check(rig.box.all().length == 0 && count(rig.lines(), "POST /v3/uploads") == 1
                && count(rig.lines(), "PUT ") == 1, "new address");

        // Deleted while uploading: no block is made.
        final Rig deleting = new Rig();
        deleting.server.connection(created(presignJson()), created("{}")).connection(ok(""));
        final Item doomed = deleting.photo(new byte[] {1, 2});
        deleting.uploader.setListener(new Runnable() {
            public void run() {
                if (deleting.uploader.percent() == 100) {
                    try {
                        deleting.box.remove(doomed);
                    } catch (IOException e) {
                        throw new AssertionError(e);
                    }
                }
            }
        });
        deleting.uploader.sendNext();
        check(count(deleting.lines(), "POST /v3/blocks") == 0
                && deleting.items.entries.isEmpty(), "deleted stays deleted");

        // Stopped while sending: the item is left exactly in doubt.
        final Rig stopping = new Rig();
        stopping.server.connection(reply(""));
        stopping.note();
        final boolean[] once = new boolean[1];
        stopping.uploader.setListener(new Runnable() {
            public void run() {
                if (!once[0]) {
                    once[0] = true;
                    stopping.uploader.stop();
                }
            }
        });
        stopping.uploader.sendNext();
        check(stopping.stored().attempts == 0 && stopping.server.requests.isEmpty()
                && !stopping.stored().maybeSent, "stopped before anything");
    }

    private static void refusals() throws Exception {
        int[] statuses = {403, 404, 422};
        for (int status : statuses) {
            Rig rig = new Rig();
            rig.server.connection(error(status));
            rig.note();
            rig.uploader.sendNext();
            Item left = rig.stored();
            check(left.state == Item.FAILED && !left.maybeSent && left.problem.length() > 0,
                    "refused " + status + ": " + left.problem);
            check(rig.uploader.retryIn() == 0, "others go on");
        }

        Rig rig = new Rig();
        rig.server.connection(error(401));
        rig.note();
        rig.uploader.sendNext();
        check(rig.uploader.isBlocked() && rig.stored().state == Item.QUEUED
                && !rig.stored().maybeSent && rig.uploader.problem().startsWith("Token"), "401");

        rig = new Rig();
        rig.server.connection(
                reply("HTTP/1.1 429 Slow down\r\nRetry-After: 90\r\nContent-Length: 0\r\n\r\n"));
        rig.note();
        rig.uploader.sendNext();
        check(rig.uploader.retryIn() > 85 && rig.uploader.retryIn() <= 90
                && rig.stored().state == Item.QUEUED && !rig.stored().maybeSent, "429");

        // A refused upload gets new addresses, a few times.
        rig = new Rig();
        Item photo = rig.photo(new byte[] {1});
        for (int i = 0; i < 3; i++) {
            check(photo.state == Item.QUEUED, "try " + i);
            rig.server.connection(created(presignJson())).connection(error(403));
            rig.uploader.sendNext();
            check(rig.stored().uploadKey.length() == 0, "address dropped");
            // The api connection is still open and would swallow the next script.
            rig.uploader.stop();
        }
        check(photo.state == Item.FAILED && photo.problem.startsWith("Upload refused"),
                "given up");

        rig = new Rig();
        rig.server.connection(created(presignJson())).connection(error(503));
        rig.photo(new byte[] {1});
        rig.uploader.sendNext();
        check(rig.stored().state == Item.QUEUED && rig.stored().uploadKey.length() > 0,
                "upload server trouble");

        // A queued item without channels cannot be sent.
        rig = new Rig();
        Item bare = rig.box.add("mk", 1, "x", null);
        rig.box.queue(bare, new long[0]);
        rig.uploader.sendNext();
        check(bare.state == Item.FAILED && rig.server.dials == 0, "no channel");
    }

    /* The same on the uploader's own thread. */
    private static void thread() throws Exception {
        Rig rig = new Rig();
        rig.server.connection(created("{}"), created("{}"), created("{}"));
        rig.note();
        rig.note();
        rig.uploader.warm();
        rig.uploader.kick();
        waitFor(rig, 2);
        check(rig.server.dials == 1, "one connection");
        rig.note();
        rig.uploader.kick();
        waitFor(rig, 3);
        rig.uploader.stop();

        // A failure pauses; kick() ends the pause.
        rig = new Rig();
        rig.note();
        rig.uploader.kick();
        for (int i = 0; i < 500 && rig.uploader.retryIn() == 0; i++) {
            Thread.sleep(10);
        }
        check(rig.uploader.retryIn() > 0 && rig.box.all().length == 1, "paused");
        Thread.sleep(100);
        check(rig.server.dials == HttpClient.ATTEMPTS, "no trying during the pause");
        rig.server.connection(created("{}"));
        rig.uploader.kick();
        waitFor(rig, 1);
        rig.uploader.stop();
    }

    /* Running out of memory is not the item's fault the first times. */
    private static void shortOfMemory() throws Exception {
        Rig rig = new Rig();
        final int[] freed = new int[1];
        rig.uploader.setLowMemory(new Runnable() {
            public void run() {
                freed[0]++;
            }
        });
        Item note = rig.note();
        rig.server.shortages = 1;
        rig.server.connection(ok(contents()), created("{}"));
        rig.uploader.sendNext();
        // It cannot be told how far the request got, so it is in doubt.
        check(freed[0] == 1 && note.state == Item.QUEUED && note.maybeSent
                && "Not enough memory".equals(note.problem) && rig.uploader.retryIn() > 0,
                "waits for memory");
        rig.uploader.sendNext();
        check(rig.box.all().length == 0 && rig.uploader.sentCount() == 1
                && rig.server.requests.size() == 2, "looked for, then sent");

        rig = new Rig();
        note = rig.note();
        rig.server.shortages = 3;
        for (int i = 0; i < 3; i++) {
            check(note.state == Item.QUEUED, "try " + i);
            rig.uploader.sendNext();
        }
        check(note.state == Item.FAILED && "Not enough memory".equals(note.problem), "given up");
    }

    /* A pause for want of a network ends when something else gets through. */
    private static void networkBack() throws Exception {
        Rig rig = new Rig();
        rig.note();
        rig.uploader.kick();
        pause(rig);
        equal("No connection", rig.uploader.problem(), "why");
        rig.uploader.networkWorks(System.currentTimeMillis());
        check(rig.uploader.retryIn() > 0, "not at once");
        rig.server.connection(created("{}"));
        rig.uploader.networkWorks(System.currentTimeMillis() + 6000);
        waitFor(rig, 1);
        // Nothing waits, so nothing happens.
        rig.uploader.networkWorks(System.currentTimeMillis() + 12000);
        rig.uploader.stop();

        // A pause the server asked for is sat out.
        rig = new Rig();
        rig.server.connection(
                reply("HTTP/1.1 429 Slow down\r\nRetry-After: 90\r\nContent-Length: 0\r\n\r\n"));
        rig.note();
        rig.uploader.kick();
        pause(rig);
        rig.uploader.networkWorks(System.currentTimeMillis() + 6000);
        check(rig.uploader.retryIn() > 60, "still waiting");
        rig.uploader.stop();
    }

    /* A thread ended by something unforeseen is replaced at the next call. */
    private static void survives() throws Exception {
        Rig rig = new Rig();
        final int[] calls = new int[1];
        rig.uploader.setListener(new Runnable() {
            public void run() {
                if (calls[0]++ == 0) {
                    throw new IllegalStateException("unforeseen");
                }
            }
        });
        Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        final Throwable[] thrown = new Throwable[1];
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread thread, Throwable e) {
                thrown[0] = e;
            }
        });
        try {
            rig.server.connection(created("{}"));
            rig.note();
            rig.uploader.kick();
            for (int i = 0; i < 500 && thrown[0] == null; i++) {
                Thread.sleep(10);
            }
            check(thrown[0] != null && rig.uploader.sending() == null, "the thread ended");
            rig.uploader.kick();
            waitFor(rig, 1);
            rig.uploader.stop();
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(old);
        }
    }

    private static void pause(Rig rig) throws InterruptedException {
        for (int i = 0; i < 500 && (rig.uploader.retryIn() == 0
                || rig.uploader.sending() != null); i++) {
            Thread.sleep(10);
        }
        check(rig.uploader.retryIn() > 0, "paused");
    }

    private static void waitFor(Rig rig, int sent) throws InterruptedException {
        for (int i = 0; i < 500 && rig.uploader.sentCount() < sent; i++) {
            Thread.sleep(10);
        }
        // Counted just before the item leaves the outbox.
        for (int i = 0; i < 100 && rig.box.all().length > 0; i++) {
            Thread.sleep(10);
        }
        check(rig.uploader.sentCount() == sent && rig.box.all().length == 0, "sent " + sent);
    }

    private static int count(List<String> lines, String prefix) {
        int n = 0;
        for (String line : lines) {
            if (line.startsWith(prefix)) {
                n++;
            }
        }
        return n;
    }

    private static byte[] created(String json) throws IOException {
        return join(reply("HTTP/1.1 201 Created\r\nContent-Length: " + json.length()
                + "\r\n\r\n"), reply(json));
    }

    private static byte[] error(int status) throws IOException {
        return reply("HTTP/1.1 " + status + " No\r\nContent-Length: 0\r\n\r\n");
    }

    private static String presignJson() {
        return "{\"expires_in\":3600,\"files\":[{\"content_type\":\"image/jpeg\",\"upload_url\":\""
                + UPLOAD_URL + "\",\"key\":\"" + UPLOAD_KEY + "\"}]}";
    }

    private static String contents(String... marks) {
        StringBuilder data = new StringBuilder();
        for (String mark : marks) {
            data.append(data.length() > 0 ? "," : "").append("{\"id\":9,\"metadata\":{\"n\":1,"
                    + "\"arena_j2me\":\"").append(mark).append("\"},\"type\":\"Text\"}");
        }
        data.append(data.length() > 0 ? "," : "")
                .append("{\"metadata\":null},{\"title\":\"arena_j2me\"}");
        return "{\"data\":[" + data + "],\"meta\":{}}";
    }

    private static String body(String request) {
        return request.substring(request.indexOf("\r\n\r\n") + 4);
    }
}
