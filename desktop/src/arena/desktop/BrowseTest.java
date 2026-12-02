package arena.desktop;

import static arena.desktop.Checks.check;
import static arena.desktop.Checks.equal;
import static arena.desktop.NetTest.join;
import static arena.desktop.NetTest.ok;
import static arena.desktop.NetTest.reply;

import arena.api.Address;
import arena.api.ArenaApi;
import arena.api.Channel;
import arena.api.Entry;
import arena.api.EntryPage;
import arena.api.ChannelInfo;
import arena.api.ChannelPage;
import arena.api.PictureAddress;
import arena.media.ByteCache;
import arena.media.EmojiSet;
import arena.media.Gif;
import arena.media.WebPicture;
import arena.net.Dialer;
import arena.net.HttpClient;
import arena.net.HttpStatusException;
import arena.net.Link;
import arena.store.ChannelList;
import arena.store.ChannelPick;
import arena.store.DiskCache;
import arena.store.Item;
import arena.store.Outbox;
import arena.store.Recents;
import arena.sync.AnimationTask;
import arena.sync.Cache;
import arena.sync.ChannelDetails;
import arena.sync.ChannelResults;
import arena.sync.Connections;
import arena.sync.Feed;
import arena.sync.Loader;
import arena.sync.PictureTask;
import arena.sync.Uploader;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Vector;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

/** Offline checks of browsing, searching and connecting. */
public final class BrowseTest {
    private static final Uploader.Source TOKEN = new Uploader.Source() {
        public String token() {
            return "the-token";
        }
    };

    public static void main(String[] args) throws Exception {
        addresses();
        contents();
        searches();
        connecting();
        channelList();
        connections();
        pictures();
        cache();
        feed();
        channelResults();
        picking();
        diskCache();
        cachedFeed();
        animationTask();
        gif();
        emoji();
        pictureAddresses();
        refusedSizes();
        channelPages();
        loader();
        cancelling();
        loaderShortOfMemory();
        loaderSurvives();
        System.out.println("browse: " + Checks.count + " checks passed");
    }

    private static void addresses() throws IOException {
        equal("images.are.na", Address.host("https://images.are.na/eyJ="), "host");
        equal("/a/b.gif?17", Address.path("https://x.cloudfront.net/a/b.gif?17"), "path");
        String[] bad = {"", "http://images.are.na/a", "https://images.are.na",
            "https:///a", "https://a:444/b", "https://u@a/b", "https://a/b c",
            "https://a/b\r\nX: y", "https://a b/c"};
        for (String url : bad) {
            try {
                Address.path(url);
                check(false, "accepted " + url);
            } catch (IOException e) {
                check(true, "refused");
            }
        }
    }

    // ---- reading replies ----

    private static final String CONTENTS = "{\"meta\":{\"current_page\":1,\"total_count\":29,"
            + "\"has_more_pages\":true},\"data\":["
            + "{\"id\":1,\"type\":\"Text\",\"base_type\":\"Block\",\"title\":null,"
            + "\"content\":{\"markdown\":\"*Hi*\",\"html\":\"<p>x</p>\",\"plain\":\"Hi\\nthere\"},"
            + "\"description\":null,\"user\":{\"id\":5,\"name\":\"Ada\",\"avatar\":\"u\"},"
            + "\"created_at\":\"2026-11-30T16:24:14Z\",\"source\":null,"
            + "\"connection\":{\"id\":7,\"position\":3},\"_links\":{\"self\":{\"href\":\"x\"}}},"
            + "{\"id\":2,\"type\":\"Image\",\"title\":\"Photo\",\"image\":{\"alt_text\":null,"
            + "\"src\":\"https://original/big.jpg\",\"file_size\":291331,"
            + "\"small\":{\"src\":\"https://images.are.na/small\",\"src_2x\":\"https://x/2\","
            + "\"width\":300},\"large\":{\"src\":\"https://images.are.na/large\"}},"
            + "\"description\":{\"plain\":\"Seen outside\"}},"
            + "{\"id\":3,\"type\":\"Link\",\"title\":\"A page\",\"image\":null,"
            + "\"content\":{\"plain\":\"the whole page\"},"
            + "\"source\":{\"url\":\"https://example.org/p\",\"title\":\"t\"}},"
            + "{\"id\":4,\"type\":\"Attachment\",\"title\":null,\"attachment\":{"
            + "\"filename\":\"voice.wav\",\"content_type\":\"audio/x-wav\",\"file_size\":29498,"
            + "\"url\":\"https://attachments.are.na/v\"}},"
            + "{\"id\":5,\"type\":\"Embed\",\"title\":\"Film\",\"embed\":{\"html\":\"<iframe>\"}},"
            + "{\"id\":6,\"type\":\"PendingBlock\",\"title\":null},"
            + "{\"id\":7,\"type\":\"Channel\",\"title\":\"Inside\",\"slug\":\"inside\","
            + "\"visibility\":\"public\",\"owner\":{\"name\":\"Bo\"},"
            + "\"counts\":{\"blocks\":1,\"contents\":12},"
            + "\"updated_at\":\"2026-11-30T16:24:14Z\",\"description\":{\"plain\":\"About\"}},"
            + "{\"id\":8,\"type\":\"Something new\"}]}";

    private static void contents() throws Exception {
        ScriptedServer server = new ScriptedServer().connection(ok(CONTENTS));
        HttpClient http = new HttpClient(ArenaApi.HOST, server, 0);
        EntryPage page = new ArenaApi(http, "t").contents(6075269, 2);
        check(server.requests.get(0).startsWith(
                "GET /v3/channels/6075269/contents?per=24&page=2&sort=position_desc HTTP/1.1\r\n"),
                "request: " + server.requests.get(0));
        check(page.hasMore && page.total == 29, "paging");
        equal(7, page.entries.size(), "the unknown kind is left out");
        Entry text = (Entry) page.entries.get(0);
        check(text.kind == Entry.TEXT && text.id == 1 && text.picture.length() == 0, "text");
        equal("Hi\nthere", text.text, "plain words");
        equal("Hi there", text.label(), "label of a text");
        equal("Ada", text.author, "author");
        check(text.created == 1796055854L, "date " + text.created);
        Entry image = (Entry) page.entries.get(1);
        check(image.kind == Entry.IMAGE && image.title.equals("Photo"), "image");
        equal("https://images.are.na/small", image.picture, "the small picture");
        equal("Seen outside", image.description, "description");
        Entry link = (Entry) page.entries.get(2);
        check(link.kind == Entry.LINK && link.text.length() == 0 && link.picture.length() == 0,
                "a link's page is not kept");
        equal("https://example.org/p", link.source, "source");
        Entry file = (Entry) page.entries.get(3);
        check(file.kind == Entry.ATTACHMENT && file.fileSize == 29498, "attachment");
        equal("voice.wav", file.label(), "label of a file");
        check(((Entry) page.entries.get(4)).kind == Entry.EMBED, "embed");
        check(((Entry) page.entries.get(5)).kind == Entry.PENDING, "pending");
        Entry channel = (Entry) page.entries.get(6);
        check(channel.kind == Entry.CHANNEL && channel.channel.id == 7
                && channel.channel.contents == 12 && channel.channel.visibility == Channel.OPEN
                && channel.channel.title.equals("Inside"), "channel");
        equal("Bo", channel.author, "owner");

        // Long words are cut.
        StringBuilder words = new StringBuilder();
        for (int i = 0; i < 3000; i++) {
            words.append("words ");
        }
        server = new ScriptedServer().connection(ok("{\"meta\":{},\"data\":[{\"id\":1,"
                + "\"type\":\"Text\",\"content\":{\"plain\":\"" + words + "\"}}]}"));
        page = new ArenaApi(new HttpClient(ArenaApi.HOST, server, 0), "t").contents(1, 1);
        equal(8003, ((Entry) page.entries.get(0)).text.length(), "cut");

        server = new ScriptedServer().connection(ok("{\"error\":1}"))
                .connection(ok("{\"error\":1}")).connection(ok("{\"error\":1}"));
        try {
            new ArenaApi(new HttpClient(ArenaApi.HOST, server, 0), "t").contents(1, 1);
            check(false, "no contents");
        } catch (IOException e) {
            check(e.getMessage().indexOf("No contents") >= 0, e.toString());
        }
    }

    private static final String FOUND = "{\"meta\":{},\"data\":["
            + "{\"id\":10,\"type\":\"Channel\",\"title\":\"Mine\",\"visibility\":\"private\","
            + "\"can\":{\"add_to\":true,\"update\":true}},"
            + "{\"id\":11,\"type\":\"Channel\",\"title\":\"Theirs\",\"can\":{\"add_to\":false}},"
            + "{\"id\":12,\"type\":\"Channel\",\"title\":\"Unsaid\",\"can\":null}]}";

    private static void searches() throws Exception {
        String empty = "{\"meta\":{\"total_count\":0,\"has_more_pages\":false},\"data\":[]}";
        ScriptedServer server = new ScriptedServer().connection(ok(empty), ok(empty), ok(FOUND),
                ok(empty));
        ArenaApi api = new ArenaApi(new HttpClient(ArenaApi.HOST, server, 0), "t");
        api.searchBlocks("old phone & ä+#?", ArenaApi.MINE, false, 1);
        check(server.requests.get(0).startsWith("GET /v3/search?query="
                + "old%20phone%20%26%20%C3%A4%2B%23%3F&type=Block&scope=my&sort=score_desc"
                + "&per=24&page=1 HTTP/1.1\r\n"), "encoded: " + server.requests.get(0));
        api.searchBlocks("a-b_c.d~E9", ArenaApi.ALL, true, 3);
        check(server.requests.get(1).startsWith("GET /v3/search?query=a-b_c.d~E9&type=Block"
                + "&scope=all&sort=created_at_desc&per=24&page=3 "), "newest, everywhere");
        ChannelPage found = api.searchChannels("m", ArenaApi.NETWORK, true, 2);
        check(server.requests.get(2).startsWith(
                "GET /v3/search?query=m&type=Channel&scope=following&per=50&page=2 "),
                "followed channels: " + server.requests.get(2));
        check(found.channels.size() == 1 && ((Channel) found.channels.get(0)).id == 10,
                "only those to add to");
        api.searchChannels("", ArenaApi.NETWORK, false, 1);
        check(server.requests.get(3).startsWith("GET /v3/search?query=*&type=Channel"
                + "&scope=following&sort=updated_at_desc&per=50&page=1 "), "without words");
        server = new ScriptedServer().connection(ok(FOUND), ok(FOUND));
        api = new ArenaApi(new HttpClient(ArenaApi.HOST, server, 0), "t");
        equal(3, api.searchChannels("m", ArenaApi.ALL, false, 1).channels.size(),
                "all of them for browsing");
        check(api.connections(77, 2).channels.size() == 3 && server.requests.get(1).startsWith(
                "GET /v3/blocks/77/connections?filter=OWN&per=100&page=2 "), "connections");

        // A block's connection is looked for through the channel's pages.
        server = new ScriptedServer().connection(
                ok("{\"meta\":{\"has_more_pages\":true},\"data\":[{\"id\":5,\"type\":\"Text\","
                        + "\"connection\":{\"id\":50,\"position\":2}}]}"),
                ok("{\"meta\":{},\"data\":[{\"id\":7,\"type\":\"Channel\",\"connection\":{\"id\":70}},"
                        + "{\"id\":7,\"type\":\"Image\",\"connection\":{\"id\":71}}]}"),
                ok("{\"meta\":{},\"data\":[]}"), status("204 No Content", ""),
                status("404 Not Found", "")).connection(status("403 Forbidden", ""));
        api = new ArenaApi(new HttpClient(ArenaApi.HOST, server, 0), "t");
        check(api.findConnection(9, 7) == 71, "the block, not the channel with its number");
        check(server.requests.get(1).startsWith(
                "GET /v3/channels/9/contents?per=100&page=2&sort=position_desc "), "paged");
        check(api.findConnection(9, 7) == 0, "not there");
        check(api.disconnect(71), "removed");
        check(server.requests.get(3).startsWith("DELETE /v3/connections/71 HTTP/1.1\r\n"),
                "request");
        check(!api.disconnect(71), "gone already");
        try {
            api.disconnect(72);
            check(false, "not allowed");
        } catch (HttpStatusException e) {
            check(e.status == 403, "refused");
        }
    }

    private static final String TAKEN = "{\"error\":\"Unprocessable Entity\",\"code\":422,"
            + "\"details\":{\"message\":\"Cannot transition state via :check_availability from "
            + ":pending (Reason(s): Channel Connections must be unique within the scope of a "
            + "channel)\"}}";

    private static byte[] status(String line, String body) throws IOException {
        return reply("HTTP/1.1 " + line + "\r\nContent-Length: " + body.length() + "\r\n\r\n"
                + body);
    }

    private static void connecting() throws Exception {
        ScriptedServer server = new ScriptedServer().connection(status("201 Created", "{}"),
                status("422 Unprocessable Entity", TAKEN));
        ArenaApi api = new ArenaApi(new HttpClient(ArenaApi.HOST, server, 0), "t");
        api.connect(53508267, 6075269);
        String request = server.requests.get(0);
        check(request.startsWith("POST /v3/connections HTTP/1.1\r\n"), "request");
        check(request.endsWith("{\"connectable_id\":53508267,\"connectable_type\":\"Block\","
                + "\"channel_ids\":[6075269]}"), "body: " + request);
        check(request.indexOf("Accept-Encoding") < 0, "the refusal must be readable");
        api.connect(53508267, 6075269);
        check(server.requests.size() == 2, "there already counts as done");

        // The same refusal, sent in chunks.
        server = new ScriptedServer().connection(reply("HTTP/1.1 422 No\r\n"
                + "Transfer-Encoding: chunked\r\n\r\n" + Integer.toHexString(TAKEN.length())
                + "\r\n" + TAKEN + "\r\n0\r\n\r\n"));
        new ArenaApi(new HttpClient(ArenaApi.HOST, server, 0), "t").connect(1, 2);
        check(server.requests.size() == 1, "chunked");

        // Any other refusal is passed on, and so is one whose reason is cut off.
        String[] others = {"{\"error\":\"Channel is full\"}", ""};
        for (String body : others) {
            server = new ScriptedServer().connection(status("422 No", body));
            try {
                new ArenaApi(new HttpClient(ArenaApi.HOST, server, 0), "t").connect(1, 2);
                check(false, "refused");
            } catch (HttpStatusException e) {
                check(e.status == 422 && e.detail.equals(body), "detail " + e.detail);
            }
        }
        server = new ScriptedServer().connection(
                reply("HTTP/1.1 422 No\r\nContent-Length: 900\r\n\r\nhalf"));
        try {
            new ArenaApi(new HttpClient(ArenaApi.HOST, server, 0), "t").connect(1, 2);
            check(false, "cut off");
        } catch (HttpStatusException e) {
            equal("half", e.detail, "what there was");
        }
    }

    // ---- stored data ----

    private static void channelList() throws Exception {
        // As 0.4 stored it.
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(1);
        out.writeLong(123);
        out.writeInt(2);
        for (int i = 1; i <= 2; i++) {
            out.writeLong(i);
            out.writeUTF("Channel " + i);
            out.writeUTF("c");
            out.writeByte(Channel.PRIVATE);
            out.writeInt(i);
            out.writeLong(5);
        }
        ChannelList old = ChannelList.decode(bytes.toByteArray());
        check(old != null && old.size() == 2 && old.synced == 123
                && old.get(1).title.equals("Channel 2") && !old.get(0).found, "version 1");

        Channel theirs = new Channel(9, "Theirs", "t", Channel.CLOSED, 4, 5);
        ChannelList with = old.including(theirs);
        check(with.size() == 3 && with.get(2).id == 9 && with.get(2).found, "added last");
        check(with.including(theirs) == with && old.including(old.get(0)) == old, "once");
        ChannelList read = ChannelList.decode(with.encode());
        check(read.size() == 3 && read.get(2).found && !read.get(1).found
                && read.get(2).visibility == Channel.CLOSED, "version 2");

        // A fresh list keeps what a search found, while it is among the recent ones.
        ChannelList fresh = new ChannelList(500, new Channel[] {old.get(0)});
        ChannelList kept = fresh.keeping(read, new long[] {2, 9});
        check(kept.size() == 2 && kept.get(1).id == 9 && kept.get(1).found, "kept");
        check(fresh.keeping(read, new long[] {2}) == fresh, "no longer recent");
        check(fresh.keeping(null, new long[] {9}) == fresh, "no earlier list");
        ChannelList own = new ChannelList(500, new Channel[] {theirs});
        check(own.keeping(read, new long[] {9}) == own && !own.get(0).found,
                "now one of the user's own");

        // It can be picked like any other.
        ChannelPick pick = new ChannelPick(read, Recents.none().touched(9), new long[] {9});
        check(pick.get(0).id == 9 && pick.isMarked(0), "first and marked");
    }

    private static void connections() throws Exception {
        MemoryStore items = new MemoryStore();
        MemoryStore media = new MemoryStore();
        Outbox outbox = new Outbox(items, media);
        Item item = outbox.addConnection("m", 1000, 53508267L, "A block",
                new long[] {4, 5}, new long[] {40, 0});
        outbox.queue(item, new long[] {1, 2, 3});
        Outbox again = new Outbox(items, media);
        again.load();
        Item read = again.all()[0];
        check(read.kind == Item.CONNECT && read.block == 53508267L && read.text.equals("A block")
                && read.channels.length == 3 && read.state == Item.QUEUED
                && read.removals.length == 2 && read.removals[1] == 5
                && read.removalIds[0] == 40 && read.removalIds[1] == 0, "stored");

        // As 0.5 stored an item, without removals, and 0.4.3, without the block.
        Item plain = new Outbox(new MemoryStore(), media).addConnection("m", 1, 8, "b",
                new long[0], new long[0]);
        check(plain.removals.length == 0, "none");
        MemoryStore other = new MemoryStore();
        new Outbox(other, media).addConnection("m", 1, 8, "b", new long[0], new long[0]);
        byte[] stored = other.entries.values().iterator().next();
        byte[] older = Arrays.copyOf(stored, stored.length - 12);
        older[0] = 4;
        items = new MemoryStore();
        items.add(older);
        again = new Outbox(items, media);
        again.load();
        check(again.all().length == 1 && again.all()[0].block == 8
                && again.all()[0].removals.length == 0, "version 4");
        older = Arrays.copyOf(stored, stored.length - 20);
        older[0] = 3;
        items = new MemoryStore();
        items.add(older);
        again = new Outbox(items, media);
        again.load();
        check(again.all().length == 1 && again.all()[0].block == 0, "version 3");

        // Three channels: one made, one there already, one refused.
        items = new MemoryStore();
        outbox = new Outbox(items, media);
        item = outbox.addConnection("m", 1000, 77, "A block", new long[0], new long[0]);
        outbox.queue(item, new long[] {1, 2, 3});
        ScriptedServer server = new ScriptedServer()
                .connection(status("201 Created", "{}"), status("422 No", TAKEN))
                .connection(status("403 Forbidden", ""))
                .connection(status("201 Created", "{}"));
        Uploader uploader = new Uploader(outbox, server, TOKEN, 0);
        uploader.sendNext();
        check(server.requests.size() == 3, "one request a channel: " + server.requests.size());
        check(server.requests.get(0).endsWith("\"channel_ids\":[1]}")
                && server.requests.get(2).endsWith("\"channel_ids\":[3]}"), "in order");
        check(!item.removed && item.state == Item.FAILED && item.channels.length == 1
                && item.channels[0] == 3, "what is left: " + item.problem);
        equal("Not allowed in one of these channels", item.problem, "why");
        again = new Outbox(items, media);
        again.load();
        check(again.all()[0].channels.length == 1, "and stored so");
        outbox.retry(item);
        uploader.sendNext();
        check(item.removed && items.entries.isEmpty() && uploader.sentCount() == 1, "done");
        uploader.stop();

        // A lost reply: asked again, the server says it is there.
        item = outbox.addConnection("m", 1000, 77, "A block", new long[0], new long[0]);
        outbox.queue(item, new long[] {1});
        server = new ScriptedServer().connection(reply(""))
                .connection(status("422 No", TAKEN));
        uploader = new Uploader(outbox, server, TOKEN, 0);
        uploader.sendNext();
        check(item.removed && server.requests.size() == 2, "repeated safely");
        uploader.stop();

        // Added first, then removed: one by a known id, one looked for, and one
        // whose known id is stale.
        item = outbox.addConnection("m", 1000, 77, "A block", new long[] {4, 5, 6},
                new long[] {40, 0, 60});
        outbox.queue(item, new long[] {1});
        String listing = "{\"meta\":{},\"data\":[{\"id\":77,\"type\":\"Text\","
                + "\"connection\":{\"id\":%}}]}";
        server = new ScriptedServer().connection(status("201 Created", "{}"),
                status("204 No Content", ""), ok(listing.replace("%", "50")),
                status("204 No Content", ""), status("404 Not Found", ""))
                .connection(ok(listing.replace("%", "61")), status("204 No Content", ""));
        uploader = new Uploader(outbox, server, TOKEN, 0);
        final List<Long> changed = new ArrayList<Long>();
        uploader.setDelivered(new Uploader.Delivered() {
            public void changed(long[] channels) {
                for (long channel : channels) {
                    changed.add(channel);
                }
            }
        });
        uploader.sendNext();
        check(item.removed, "all done: " + item.problem);
        String[] expected = {"POST /v3/connections ", "DELETE /v3/connections/40 ",
            "GET /v3/channels/5/contents?", "DELETE /v3/connections/50 ",
            "DELETE /v3/connections/60 ", "GET /v3/channels/6/contents?",
            "DELETE /v3/connections/61 "};
        equal(expected.length, server.requests.size(), "requests");
        for (int i = 0; i < expected.length; i++) {
            check(server.requests.get(i).startsWith(expected[i]), server.requests.get(i));
        }
        equal("[1, 4, 5, 6]", changed.toString(), "told which channels changed");
        uploader.stop();

        // Nothing but a removal, from a channel the block has left already.
        item = outbox.addConnection("m", 1000, 77, "A block", new long[] {4}, new long[] {0});
        outbox.queue(item, new long[0]);
        server = new ScriptedServer().connection(ok("{\"meta\":{},\"data\":[]}"));
        uploader = new Uploader(outbox, server, TOKEN, 0);
        uploader.sendNext();
        check(item.removed && server.requests.size() == 1, "nothing to remove");
        uploader.stop();
    }

    // ---- pictures ----

    private static BufferedImage frame(Color color, int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, width, height);
        g.setColor(Color.BLACK);
        g.fillOval(width / 4, height / 4, width / 2, height / 2);
        g.dispose();
        return image;
    }

    private static byte[] animation(int width, int height) throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("gif");
        ImageWriter writer = writers.next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageOutputStream out = ImageIO.createImageOutputStream(bytes);
        writer.setOutput(out);
        writer.prepareWriteSequence(null);
        Color[] colors = {Color.RED, Color.GREEN, Color.BLUE};
        for (Color color : colors) {
            writer.writeToSequence(new javax.imageio.IIOImage(frame(color, width, height), null,
                    null), null);
        }
        writer.endWriteSequence();
        out.close();
        return bytes.toByteArray();
    }

    private static byte[] read(byte[] file) throws IOException {
        return WebPicture.read(new ByteArrayInputStream(file));
    }

    private static void pictures() throws Exception {
        byte[] gif = animation(120, 90);
        byte[] first = read(gif);
        check(first != null && first.length < gif.length / 2, "one of three frames");
        check(first[first.length - 1] == 0x3b, "ended");
        check(Arrays.equals(Arrays.copyOf(first, first.length - 1),
                Arrays.copyOf(gif, first.length - 1)), "copied as it was");
        BufferedImage shown = ImageIO.read(new ByteArrayInputStream(first));
        check(shown.getWidth() == 120 && shown.getHeight() == 90, "size");
        check((shown.getRGB(2, 2) & 0xffffff) == 0xff0000, "the first frame");
        javax.imageio.stream.ImageInputStream in =
                ImageIO.createImageInputStream(new ByteArrayInputStream(first));
        javax.imageio.ImageReader reader = ImageIO.getImageReadersByFormatName("gif").next();
        reader.setInput(in);
        equal(1, reader.getNumImages(true), "frames");

        // Nothing after the first frame is read.
        final byte[] cut = Arrays.copyOf(gif, first.length - 1);
        byte[] result = WebPicture.read(new InputStream() {
            private int at;

            public int read() throws IOException {
                if (at == cut.length) {
                    throw new IOException("read past the frame");
                }
                return cut[at++] & 255;
            }

            public int read(byte[] b, int off, int len) throws IOException {
                if (at == cut.length) {
                    throw new IOException("read past the frame");
                }
                int n = Math.min(Math.min(len, 7), cut.length - at);
                System.arraycopy(cut, at, b, off, n);
                at += n;
                return n;
            }
        });
        equal(first, result, "stops at the frame's end");

        // A GIF with its own colour table for the frame, and extensions.
        byte[] own = join(reply("GIF89a"), new byte[] {2, 0, 1, 0, 0, 0, 0},
                new byte[] {0x21, (byte) 0xf9, 4, 0, 0, 0, 0, 0},
                new byte[] {0x2c, 0, 0, 0, 0, 2, 0, 1, 0, (byte) 0x80},
                new byte[] {0, 0, 0, -1, -1, -1}, new byte[] {2, 2, 0x44, 0x0a, 0},
                new byte[] {0x3b});
        equal(own, read(own), "a single frame is unchanged");
        for (int length = 0; length < own.length - 1; length++) {
            check(read(Arrays.copyOf(own, length)) == null || length >= 4 && own[0] != 'G',
                    "cut short at " + length);
        }
        check(read(join(reply("GIF89a"), new byte[] {2, 0, 1, 0, 0, 0, 0, 0x3b})) == null,
                "no frame");
        byte[] huge = own.clone();
        huge[7] = 0x7f;
        huge[9] = 0x7f;
        check(read(huge) == null, "too many pixels");

        BufferedImage big = new BufferedImage(1200, 900, BufferedImage.TYPE_INT_RGB);
        java.util.Random random = new java.util.Random(3);
        for (int x = 0; x < 1200; x++) {
            for (int y = 0; y < 900; y++) {
                big.setRGB(x, y, random.nextInt());
            }
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(big, "gif", bytes);
        check(bytes.size() > WebPicture.LIMIT && read(bytes.toByteArray()) == null,
                "a frame over the limit");

        byte[] jpeg = new byte[30000];
        random.nextBytes(jpeg);
        jpeg[0] = (byte) 0xff;
        equal(jpeg, read(jpeg), "other files come whole");
        check(read(new byte[WebPicture.LIMIT]).length == WebPicture.LIMIT, "at the limit");
        check(read(new byte[WebPicture.LIMIT + 1]) == null, "over the limit");
        check(read(new byte[0]) == null, "nothing");
    }

    private static void cache() {
        ByteCache cache = new ByteCache(100);
        byte[] a = new byte[25];
        cache.put("a", a);
        cache.put("b", new byte[25]);
        cache.put("c", new byte[25]);
        cache.put("d", new byte[25]);
        check(cache.get("a") == a, "kept");
        cache.put("e", new byte[10]);
        check(cache.get("b") == null && cache.get("a") != null, "the one unused longest goes");
        cache.put("f", new byte[26]);
        check(cache.get("f") == null, "too large to keep");
        cache.put("a", new byte[1]);
        check(cache.get("a") == a, "not replaced");
        for (int i = 0; i < 50; i++) {
            cache.put("n" + i, new byte[25]);
        }
        check(cache.get("n49") != null && cache.get("n46") != null && cache.get("n45") == null,
                "stays within its room");
        cache.clear();
        check(cache.get("n49") == null, "cleared");
    }

    // ---- paging ----

    private static String page(int from, int to, boolean more) {
        StringBuilder data = new StringBuilder();
        for (int i = from; i < to; i++) {
            data.append(data.length() > 0 ? "," : "").append("{\"id\":").append(i)
                    .append(",\"type\":\"Text\"}");
        }
        return "{\"meta\":{\"total_count\":50,\"has_more_pages\":" + more + "},\"data\":["
                + data + "]}";
    }

    private static void run(Loader.Source source, HttpClient http) {
        Loader.Task task = source.next();
        check(task != null, "something wanted");
        equal(ArenaApi.HOST, task.host(), "host");
        try {
            task.run(http);
        } catch (Exception e) {
            task.failed(e);
        }
    }

    private static void feed() throws Exception {
        Feed feed = Feed.ofChannel(TOKEN, 5, null);
        check(feed.needsMore() && feed.size() == 0 && feed.total() == -1, "new");
        ScriptedServer server = new ScriptedServer().connection(ok(page(1, 25, true)),
                ok(page(24, 48, true)), status("404 Not Found", ""))
                .connection(ok(page(48, 51, false)));
        HttpClient http = new HttpClient(ArenaApi.HOST, server, 0);
        run(feed, http);
        check(feed.size() == 24 && feed.total() == 50 && !feed.isComplete(), "first page");
        check(feed.next() == null && !feed.needsMore(), "no more until looked at");
        feed.reached(14);
        check(feed.next() == null, "still enough ahead");
        feed.reached(15);
        feed.reached(3);
        run(feed, http);
        check(server.requests.get(1).indexOf("&page=2&") > 0, "second page");
        equal(47, feed.size(), "one that came twice is listed once");
        feed.reached(46);
        run(feed, http);
        check(feed.failure() instanceof HttpStatusException && feed.next() == null, "failed");
        check(feed.size() == 47, "kept what there was");
        feed.retry();
        run(feed, http);
        check(server.requests.get(3).indexOf("&page=3&") > 0, "the same page again");
        check(feed.size() == 50 && feed.isComplete() && feed.failure() == null
                && feed.next() == null && feed.get(49).id == 50, "complete");
        check(feed.get(50).kind == Entry.PENDING && feed.get(-1).id == 0, "past the ends");

        // An empty page ends it, whatever the server says.
        feed = Feed.search(TOKEN, "x", ArenaApi.NETWORK, true);
        check(feed.query().equals("x") && feed.isNewestFirst() && feed.channel() == 0,
                "a search");
        server = new ScriptedServer().connection(ok(page(1, 1, true)));
        run(feed, new HttpClient(ArenaApi.HOST, server, 0));
        check(feed.isComplete() && server.requests.get(0).startsWith(
                "GET /v3/search?query=x&type=Block&scope=following&sort=created_at_desc&"),
                "empty");
        check(!feed.resorted().isNewestFirst() && feed.resorted().query().equals("x"),
                "sorted the other way");

        // Without a token nothing is sent.
        feed = Feed.ofChannel(new Uploader.Source() {
            public String token() {
                return null;
            }
        }, 5, null);
        server = new ScriptedServer();
        run(feed, new HttpClient(ArenaApi.HOST, server, 0));
        check(feed.failure() != null && server.dials == 0, "no token");
    }

    /* Makes a cached page look old, so that it is checked again. */
    private static void age(Cache cache, String key) throws IOException {
        EntryPage page = EntryPage.decode(cache.get(key));
        page.fetched -= 60000;
        cache.put(key, page.encode());
    }

    private static void cachedFeed() throws Exception {
        // A page survives being stored.
        ScriptedServer server = new ScriptedServer().connection(ok(CONTENTS));
        EntryPage original = new ArenaApi(new HttpClient(ArenaApi.HOST, server, 0), "t")
                .contents(1, 1);
        original.fetched = 12345;
        EntryPage copy = EntryPage.decode(original.encode());
        check(copy.fetched == 12345 && copy.total == 29 && copy.hasMore
                && copy.entries.size() == 7 && copy.sameAs(original), "round trip");
        Entry channel = (Entry) copy.entries.get(6);
        check(channel.channel.contents == 12 && channel.channel.visibility == Channel.OPEN,
                "channel kept");
        copy.fetched = 1;
        check(copy.sameAs(original) && copy.fetched == 1, "the date does not count");
        ((Entry) copy.entries.get(0)).title = "Changed";
        check(!copy.sameAs(original), "a change does");
        byte[] bytes = original.encode();
        check(EntryPage.decode(Arrays.copyOf(bytes, bytes.length - 3)) == null
                && EntryPage.decode(new byte[0]) == null, "unreadable");

        Cache cache = new Cache(100000, null);
        server = new ScriptedServer().connection(ok(page(1, 25, true)),
                ok(page(25, 49, true)));
        HttpClient http = new HttpClient(ArenaApi.HOST, server, 0);
        Feed feed = Feed.ofChannel(TOKEN, 5, cache);
        run(feed, http);
        feed.reached(23);
        run(feed, http);
        check(cache.get(Feed.key(5) + 1) != null && cache.get(Feed.key(5) + 2) != null,
                "pages stored");

        // Seen a moment ago: no request at all.
        feed = Feed.ofChannel(TOKEN, 5, cache);
        server = new ScriptedServer();
        http = new HttpClient(ArenaApi.HOST, server, 0);
        run(feed, http);
        feed.reached(23);
        run(feed, http);
        check(feed.size() == 48 && server.dials == 0, "from the cache");

        // Seen a while ago: shown at once, then checked. Unchanged, so the second
        // page comes from the cache as well.
        age(cache, Feed.key(5) + 1);
        feed = Feed.ofChannel(TOKEN, 5, cache);
        server = new ScriptedServer().connection(ok(page(1, 25, true)));
        http = new HttpClient(ArenaApi.HOST, server, 0);
        run(feed, http);
        check(feed.size() == 24 && server.dials == 0 && feed.needsMore(), "shown first");
        run(feed, http);
        feed.reached(23);
        run(feed, http);
        check(feed.size() == 48 && server.requests.size() == 1, "checked and unchanged");

        // Changed: everything starts over and the old second page goes.
        age(cache, Feed.key(5) + 1);
        feed = Feed.ofChannel(TOKEN, 5, cache);
        server = new ScriptedServer().connection(ok(page(100, 103, false)));
        http = new HttpClient(ArenaApi.HOST, server, 0);
        run(feed, http);
        run(feed, http);
        check(feed.size() == 3 && feed.get(0).id == 100 && feed.isComplete(), "replaced");
        check(cache.get(Feed.key(5) + 2) == null && cache.get(Feed.key(5) + 1) != null,
                "old pages forgotten");

        // No connection: the copy stays, and says so.
        age(cache, Feed.key(5) + 1);
        feed = Feed.ofChannel(TOKEN, 5, cache);
        server = new ScriptedServer();
        http = new HttpClient(ArenaApi.HOST, server, 0);
        run(feed, http);
        run(feed, http);
        check(feed.size() == 3 && feed.isStale() && feed.failure() == null
                && feed.next() == null, "offline");

        // Asked for anew, nothing comes from the cache.
        feed.reload();
        check(feed.size() == 0 && !feed.isStale() && cache.get(Feed.key(5) + 1) == null
                && feed.needsMore(), "reload");
        // A task of before the reload changes nothing.
        server = new ScriptedServer().connection(ok(page(1, 4, false)));
        feed = Feed.ofChannel(TOKEN, 6, cache);
        Loader.Task late = feed.next();
        feed.reload();
        late.run(new HttpClient(ArenaApi.HOST, server, 0));
        check(feed.size() == 0, "late page dropped");
    }

    private static void channelResults() throws Exception {
        ChannelResults search = new ChannelResults(TOKEN, "m", ArenaApi.ALL, true);
        String more = "{\"meta\":{\"has_more_pages\":true},\"data\":["
                + "{\"id\":10,\"type\":\"Channel\",\"can\":{\"add_to\":true}},"
                + "{\"id\":20,\"type\":\"Channel\",\"can\":{\"add_to\":true}}]}";
        ScriptedServer server = new ScriptedServer().connection(ok(more),
                status("403 Forbidden", "")).connection(ok(more), ok(more), ok(more), ok(more),
                ok(more), ok(more));
        HttpClient http = new HttpClient(ArenaApi.HOST, server, 0);
        run(search, http);
        check(search.size() == 2 && !search.isComplete(), "first page");
        run(search, http);
        check(search.failure() != null && search.next() == null, "failed");
        search.retry();
        // Pages that bring nothing new are not asked for without end.
        int pages = 0;
        while (search.next() != null) {
            run(search, http);
            pages++;
        }
        check(pages == 5 && search.isComplete() && search.size() == 2, "gave up: " + pages);
        check(server.requests.get(2).indexOf("&page=2 ") > 0, "asked again");

        Connections connections = new Connections(TOKEN, 77);
        server = new ScriptedServer().connection(
                ok(more), ok("{\"meta\":{},\"data\":[{\"id\":30,\"type\":\"Channel\"}]}"));
        http = new HttpClient(ArenaApi.HOST, server, 0);
        run(connections, http);
        check(!connections.isComplete() && connections.channels().length == 0, "not all yet");
        run(connections, http);
        check(connections.isComplete() && connections.channels().length == 3
                && connections.next() == null, "all");
    }

    private static void picking() {
        Channel[] all = new Channel[40];
        for (int i = 0; i < all.length; i++) {
            all[i] = new Channel(i + 1, "Channel " + (char) ('z' - i % 26) + i, "c", 0, 0, 0);
        }
        ChannelList list = new ChannelList(1, all);
        long[] connected = new long[25];
        for (int i = 0; i < connected.length; i++) {
            connected[i] = i + 1;
        }
        Recents recents = Recents.none().after(new long[] {30, 3});
        ChannelPick pick = new ChannelPick(list, recents, connected, connected);
        check(pick.markedCount() == 25, "all it is in are marked, beyond the limit");
        for (int row = 0; row < 25; row++) {
            check(pick.isConnected(row) && pick.isMarked(row), "connected first");
        }
        check(pick.get(25).id == 30 && !pick.isConnected(25), "then the recent ones");
        check(pick.startsRest(25) && pick.startsRest(26) && !pick.startsRest(24)
                && !pick.startsRest(27), "dividers");
        check(pick.added().length == 0 && pick.removed().length == 0, "no change");
        check(pick.toggleId(3) && pick.toggleId(30) && pick.toggleId(31), "change");
        equal("[30, 31]", Arrays.toString(sorted(pick.added())), "added");
        equal("[3]", Arrays.toString(pick.removed()), "removed");
        check(!pick.isMarkedId(3) && pick.isConnectedId(3) && !pick.toggleId(999), "by id");
        pick.revert();
        check(pick.added().length == 0 && pick.removed().length == 0
                && pick.markedCount() == 25, "reverted");
        pick.clearMarks();
        check(pick.removed().length == 25, "all unmarked");
        int added = 0;
        for (long id = 26; id <= 40; id++) {
            added += pick.toggleId(id) ? 1 : 0;
        }
        check(added == 15, "room for new ones");
        check(pick.toggleId(1), "marking what it is in takes no room");
    }

    private static long[] sorted(long[] ids) {
        Arrays.sort(ids);
        return ids;
    }

    private static int taken(MemoryStore store) {
        int used = 0;
        for (byte[] b : store.entries.values()) {
            used += b.length;
        }
        return used;
    }

    private static void diskCache() throws Exception {
        final MemoryStore things = new MemoryStore();
        MemoryStore list = new MemoryStore();
        final int[] flash = {10 * 1024 * 1024};
        final int[] asked = new int[1];
        DiskCache.Room room = new DiskCache.Room() {
            public long free() {
                asked[0]++;
                return flash[0] < 0 ? -1 : flash[0] - taken(things);
            }

            public int store() {
                return 100 * 1024 * 1024;
            }
        };
        DiskCache cache = new DiskCache(things, list, room);
        cache.setLimit(2 * 1024 * 1024);
        check(cache.get("a") == null && cache.used() == 0, "empty");
        byte[] a = new byte[100000];
        a[5] = 7;
        cache.put("a", a);
        equal(a, cache.get("a"), "kept");
        cache.put("a", new byte[10]);
        check(cache.get("a").length == 10 && things.entries.size() == 1, "replaced");
        cache.put("big", new byte[300000]);
        check(cache.get("big") == null, "too large");

        // No more than the limit, the one unused longest going first.
        for (int i = 0; i < 30; i++) {
            cache.put("n" + i, new byte[100000]);
            cache.get("a");
        }
        int most = 2 * 1024 * 1024;
        check(cache.used() <= most && cache.used() > most - 100000, "full: " + cache.used());
        check(cache.get("a") != null && cache.get("n0") == null && cache.get("n29") != null,
                "oldest gone");
        check(asked[0] == 1, "the free room is not asked for each time: " + asked[0]);

        // A lower limit takes effect at once when asked for.
        cache.setLimit(DiskCache.USUAL);
        cache.trim();
        check(cache.used() <= DiskCache.USUAL && cache.get("n29") != null, "trimmed");

        // Stored from run to run.
        cache.flush();
        int used = cache.used();
        cache = new DiskCache(things, list, room);
        check(cache.used() == used && cache.get("n29") != null && list.entries.size() == 1,
                "read back");

        // Entries written after the list was are cleared away.
        things.add(new byte[50]);
        cache = new DiskCache(things, list, room);
        check(cache.used() == used && things.entries.size() == used / 100000 + 1, "orphans");

        cache.removeAll("n2");
        check(cache.get("n29") == null && cache.get("a") != null, "by the start of the key");
        cache.clear();
        check(cache.used() == 0 && things.entries.isEmpty(), "cleared");

        // Room is left for captures, whatever the limit: the free room here is
        // what the cache may have and no more.
        cache = new DiskCache(things, list, room);
        cache.setLimit(4 * 1024 * 1024);
        flash[0] = DiskCache.RESERVE + 150000;
        cache.put("x", new byte[100000]);
        cache.put("y", new byte[40000]);
        cache.put("z", new byte[100000]);
        check(cache.used() <= 150000 && cache.get("z") != null, "within what is spare: "
                + cache.used());
        // The phone has filled up in the meantime: a new run gives way.
        cache.flush();
        flash[0] = DiskCache.RESERVE - 1;
        cache = new DiskCache(things, list, room);
        cache.trim();
        check(cache.used() == 0 && things.entries.isEmpty() && list.entries.isEmpty(),
                "all given back");
        cache.put("w", new byte[100]);
        check(cache.get("w") == null, "none to spare");

        // Switched off.
        flash[0] = 10 * 1024 * 1024;
        cache = new DiskCache(things, list, room);
        cache.setLimit(0);
        cache.put("o", new byte[100]);
        check(cache.get("o") == null && things.entries.isEmpty(), "off");

        // When the free room cannot be told, the limit and the store decide.
        flash[0] = -1;
        cache = new DiskCache(things, list, room);
        cache.put("q", new byte[100]);
        check(cache.get("q") != null, "unknown room");
        cache.clear();
        cache = new DiskCache(things, list, new DiskCache.Room() {
            public long free() {
                return -1;
            }

            public int store() {
                return 3000 - taken(things);
            }
        });
        cache.put("r", new byte[1000]);
        cache.put("s", new byte[1000]);
        cache.put("t", new byte[2500]);
        check(cache.get("t") == null && cache.used() <= 2000, "half a small store");
        cache.clear();
        flash[0] = 10 * 1024 * 1024;
        cache = new DiskCache(things, list, room);

        // A store that fails, and a list that cannot be read, cost only the cache.
        flash[0] = 10 * 1024 * 1024;
        things.full = true;
        cache.put("v", new byte[100]);
        check(cache.get("v") == null, "full store");
        things.full = false;
        cache.put("l", new byte[10]);
        cache.flush();
        list.entries.put(list.ids()[0], new byte[] {1, 0, 0});
        cache = new DiskCache(things, list, room);
        check(cache.used() == 0 && things.entries.isEmpty(), "broken list");
        cache.put("u", new byte[100]);
        cache.flush();
        check(new DiskCache(things, list, room).get("u") != null, "works again");

        Cache both = new Cache(1000, cache);
        both.put("k", new byte[100]);
        both.put("large", new byte[500]);
        check(both.get("k") != null && both.get("large") != null && both.stored() >= 700,
                "memory and disk");
        both.removeAll("lar");
        check(both.get("large") == null, "gone from both");
        both.clear();
        check(both.get("k") == null && both.stored() == 0, "cleared");
    }

    /* Notes what an animation task hands over. */
    private static final class Taken implements AnimationTask.Receiver {
        final List<Integer> lengths = new ArrayList<Integer>();
        byte[] file;
        boolean finished;
        int stopAfter = Integer.MAX_VALUE;
        Throwable failure;

        public boolean more(String url, byte[] data, int length, boolean done) {
            check(!finished, "nothing after the end");
            Checks.count--;
            lengths.add(length);
            file = data;
            finished = done;
            return lengths.size() < stopAfter;
        }

        public void missed(String url, Throwable why) {
            failure = why;
        }
    }

    private static void animationTask() throws Exception {
        String url = "https://x.cloudfront.net/a.gif?1";
        check(PictureTask.isAnimation(url) && PictureTask.isAnimation("https://a/B.GIF")
                && !PictureTask.isAnimation("https://images.are.na/eyJ=")
                && !PictureTask.isAnimation("https://a/gif") && !PictureTask.isAnimation(""),
                "which pictures may move");
        byte[] file = new byte[70000];
        new java.util.Random(5).nextBytes(file);
        byte[] reply = join(reply("HTTP/1.1 200 OK\r\nContent-Length: 70000\r\n\r\n"), file);
        ScriptedServer server = new ScriptedServer().connection(reply);
        Cache cache = new Cache(1000000, null);
        Taken taken = new Taken();
        AnimationTask task = new AnimationTask(url, url, cache, 100000, taken);
        equal("x.cloudfront.net", task.host(), "host");
        task.run(new HttpClient(task.host(), server, 0));
        check(taken.finished && taken.lengths.size() >= 4
                && taken.lengths.get(taken.lengths.size() - 1) == 70000, "in steps");
        equal(file, Arrays.copyOf(taken.file, 70000), "whole");

        // Whole, so kept; the next one needs no connection.
        taken = new Taken();
        server = new ScriptedServer();
        new AnimationTask(url, url, cache, 100000, taken)
                .run(new HttpClient("x.cloudfront.net", server, 0));
        check(taken.finished && taken.lengths.size() == 1 && server.dials == 0, "cached");

        // Cut off at the limit, and then not kept.
        cache.clear();
        server = new ScriptedServer().connection(reply);
        taken = new Taken();
        new AnimationTask(url, url, cache, 40000, taken)
                .run(new HttpClient("x.cloudfront.net", server, 0));
        check(taken.finished && taken.lengths.get(taken.lengths.size() - 1) == 40000
                && taken.file.length == 40000, "cut off");
        check(cache.get("anim:" + url) == null, "a part is not kept");

        // Not wanted any more.
        server = new ScriptedServer().connection(reply);
        taken = new Taken();
        taken.stopAfter = 1;
        new AnimationTask(url, url, cache, 100000, taken)
                .run(new HttpClient("x.cloudfront.net", server, 0));
        check(!taken.finished && taken.lengths.size() == 1, "stopped");

        server = new ScriptedServer().connection(status("202 Accepted", ""));
        taken = new Taken();
        try {
            new AnimationTask(url, url, cache, 100000, taken)
                    .run(new HttpClient("x.cloudfront.net", server, 0));
            check(false, "no picture");
        } catch (IOException e) {
            check(taken.lengths.isEmpty(), "refused");
        }
    }

    // ---- pictures at the size wanted ----

    private static String spec(String address) {
        equal("https://images.are.na/", address.substring(0, 22), "the picture server");
        return new String(java.util.Base64.getDecoder().decode(address.substring(22)));
    }

    private static String offered(String json) {
        return "https://images.are.na/"
                + java.util.Base64.getEncoder().encodeToString(json.getBytes());
    }

    private static void pictureAddresses() throws Exception {
        String url = offered("{\"bucket\":\"arena_images\",\"key\":\"53528705/original_61.jpg\","
                + "\"edits\":{\"resize\":{\"width\":400,\"height\":400},\"rotate\":null}}");
        equal("{\"bucket\":\"arena_images\",\"key\":\"53528705/original_61.jpg\",\"edits\":"
                + "{\"resize\":{\"width\":71,\"height\":71,\"fit\":\"inside\","
                + "\"withoutEnlargement\":true},\"flatten\":{\"background\":{\"r\":255,\"g\":255,"
                + "\"b\":255}},\"toFormat\":\"jpeg\",\"jpeg\":{\"quality\":70},\"rotate\":null}}",
                spec(PictureAddress.still(url, 71)), "a still");
        String gif = "https://d2w9rnfcy7mm78.cloudfront.net/24/original_10.gif?1701044583";
        equal("{\"bucket\":\"arena_images\",\"key\":\"24/original_10.gif\",\"edits\":"
                + "{\"resize\":{\"width\":160,\"height\":160,\"fit\":\"inside\","
                + "\"withoutEnlargement\":true},\"gif\":{\"colours\":64,\"dither\":0}}}",
                spec(PictureAddress.animation(gif, 160)), "an animation");
        check(spec(PictureAddress.still(gif, 50)).indexOf("\"toFormat\":\"jpeg\"") > 0,
                "a GIF's first frame");
        // Names of every length, so that each kind of ending is encoded.
        for (int i = 1; i < 12; i++) {
            String name = "abcdefghijk".substring(0, i) + "/\u00e4~?.png";
            String made = PictureAddress.still(offered("{\"bucket\":\"arena_images\",\"key\":\""
                    + name + "\"}"), 9);
            check(spec(made).length() > 0, "encodes");
        }
        // Anything not understood is left as it is.
        String[] others = {"https://images.are.na/not base64!", "https://images.are.na/aGVsbG8=",
            "https://images.are.na/pic/1", "https://images.are.na/ppppppp/",
            offered("{\"bucket\":\"other\",\"key\":\"a.jpg\"}"),
            offered("{\"bucket\":\"arena_images\"}"),
            offered("{\"bucket\":\"arena_images\",\"key\":\"a\\\"b\"}"),
            "https://d2.cloudfront.net/1/file.pdf", "https://example.org/a.gif", "nonsense", ""};
        for (String other : others) {
            equal(other, PictureAddress.still(other, 10), "left alone");
            equal(other, PictureAddress.animation(other, 10), "left alone");
        }
        PictureAddress.refuse(gif);
        check(PictureAddress.still(gif, 50).equals(gif)
                && PictureAddress.animation(gif, 50).equals(gif), "refused once, not made again");
    }

    private static void refusedSizes() throws Exception {
        final String url = "https://d9.cloudfront.net/1/original_a.gif";
        final Wanted source = new Wanted() ;
        String made = PictureAddress.still(url, 70);
        ScriptedServer server = new ScriptedServer().connection(status("400 No", ""));
        PictureTask task = new PictureTask(url, made, source.cache, source);
        try {
            task.run(new HttpClient(task.host(), server, 0));
            check(false, "refused");
        } catch (IOException e) {
            task.failed(e);
        }
        check(source.missed.isEmpty() && PictureAddress.still(url, 70).equals(url),
                "not missed: the offered address comes next");
        task = new PictureTask(url, url, source.cache, source);
        equal("d9.cloudfront.net", task.host(), "the offered server");
        task.failed(new IOException("No picture"));
        equal(1, source.missed.size(), "then it is missed");

        // A lost connection says nothing about the address.
        String other = "https://d9.cloudfront.net/2/original_b.gif";
        new PictureTask(other, PictureAddress.still(other, 70), source.cache, source)
                .failed(new IOException("Connection stalled"));
        check(source.missed.size() == 2 && !PictureAddress.still(other, 70).equals(other),
                "network trouble");
    }

    private static void channelPages() throws Exception {
        String page = "{\"id\":9,\"type\":\"Channel\",\"title\":\"Readings\",\"visibility\":\"closed\","
                + "\"description\":{\"markdown\":\"*a*\",\"plain\":\"About it\"},"
                + "\"owner\":{\"id\":1,\"name\":\"Baron\"},\"counts\":{\"blocks\":404,"
                + "\"channels\":68,\"contents\":472,\"collaborators\":15},"
                + "\"created_at\":\"2016-12-05T21:22:07Z\",\"updated_at\":\"2026-11-29T02:47:43Z\","
                + "\"collaborators\":[{\"name\":\"x\"}]}";
        String count = "{\"meta\":{\"per_page\":1,\"total_count\":666},\"data\":[{\"type\":\"User\"}]}";
        ScriptedServer server = new ScriptedServer().connection(ok(page), ok(count));
        Cache cache = new Cache(100000, null);
        ChannelDetails details = new ChannelDetails(TOKEN, 9, cache);
        check(details.info() == null && details.needsMore(), "new");
        HttpClient http = new HttpClient(ArenaApi.HOST, server, 0);
        run(details, http);
        check(details.info() == null && server.dials == 0, "nothing cached");
        run(details, http);
        ChannelInfo info = details.info();
        check(info.title.equals("Readings") && info.owner.equals("Baron")
                && info.description.equals("About it") && info.visibility == Channel.CLOSED
                && info.blocks == 404 && info.channels == 68 && info.collaborators == 15
                && info.followers == -1 && info.created == 1480972927L
                && info.updated > info.created, "the page");
        run(details, http);
        check(details.info().followers == 666 && details.next() == null, "followers");
        check(server.requests.get(0).startsWith("GET /v3/channels/9 HTTP/1.1")
                && server.requests.get(1).startsWith("GET /v3/channels/9/followers?per=1 "),
                "requests");

        // Seen before: shown at once, then asked for again; offline it stays.
        details = new ChannelDetails(TOKEN, 9, cache);
        server = new ScriptedServer();
        http = new HttpClient(ArenaApi.HOST, server, 0);
        run(details, http);
        check(details.info().followers == 666 && server.dials == 0, "from the cache");
        run(details, http);
        check(details.failure() != null && details.info() != null && details.next() == null,
                "offline");
        details.retry();
        server = new ScriptedServer().connection(ok(page), ok(count));
        http = new HttpClient(ArenaApi.HOST, server, 0);
        run(details, http);
        check(details.info().followers == 666, "the old count until the new one");
        run(details, http);
        check(ChannelInfo.decode(new byte[] {1, 0}) == null, "unreadable");

        String listed = "{\"meta\":{\"total_count\":214,\"has_more_pages\":false},\"data\":["
                + "{\"id\":5,\"type\":\"Channel\",\"title\":\"Up\"}]}";
        server = new ScriptedServer().connection(ok(listed), ok(listed));
        http = new HttpClient(ArenaApi.HOST, server, 0);
        ChannelResults of = ChannelResults.ofBlock(TOKEN, 77);
        check(of.total() == -1, "unknown");
        run(of, http);
        check(of.total() == 214 && of.size() == 1 && of.isComplete(), "a block's channels");
        run(ChannelResults.ofChannel(TOKEN, 9), http);
        check(server.requests.get(0).startsWith(
                "GET /v3/blocks/77/connections?per=24&page=1&sort=created_at_desc "),
                server.requests.get(0));
        check(server.requests.get(1).startsWith(
                "GET /v3/channels/9/connections?per=24&page=1&sort=created_at_desc "),
                server.requests.get(1));
    }

    // ---- animated pictures ----

    private static byte[] animation(BufferedImage[] frames, boolean interlaced)
            throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageOutputStream out = ImageIO.createImageOutputStream(bytes);
        writer.setOutput(out);
        writer.prepareWriteSequence(null);
        javax.imageio.ImageWriteParam how = writer.getDefaultWriteParam();
        how.setProgressiveMode(interlaced ? javax.imageio.ImageWriteParam.MODE_DEFAULT
                : javax.imageio.ImageWriteParam.MODE_DISABLED);
        for (BufferedImage frame : frames) {
            writer.writeToSequence(new javax.imageio.IIOImage(frame, null, null), how);
        }
        writer.endWriteSequence();
        out.close();
        return bytes.toByteArray();
    }

    /* A frame of many colours, so that the codes grow to their longest. */
    private static BufferedImage noise(int width, int height, int seed) {
        java.awt.image.IndexColorModel colors;
        byte[] r = new byte[256];
        byte[] g = new byte[256];
        byte[] b = new byte[256];
        for (int i = 0; i < 256; i++) {
            r[i] = (byte) i;
            g[i] = (byte) (i * 7);
            b[i] = (byte) (255 - i);
        }
        colors = new java.awt.image.IndexColorModel(8, 256, r, g, b);
        BufferedImage image = new BufferedImage(width, height,
                BufferedImage.TYPE_BYTE_INDEXED, colors);
        java.util.Random random = new java.util.Random(seed);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                // Runs and noise by turns.
                image.getRaster().setSample(x, y, 0,
                        y % 3 == 0 ? (x / 9 + seed) & 255 : random.nextInt(256));
            }
        }
        return image;
    }

    private static void compare(BufferedImage expected, Gif gif, String what) {
        int width = gif.width();
        int height = gif.height();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int sx = (int) ((2L * x + 1) * expected.getWidth() / (2 * width));
                int sy = (int) ((2L * y + 1) * expected.getHeight() / (2 * height));
                if (gif.pixels()[y * width + x] != expected.getRGB(sx, sy)) {
                    check(false, what + " at " + x + "," + y + ": "
                            + Integer.toHexString(gif.pixels()[y * width + x]) + " for "
                            + Integer.toHexString(expected.getRGB(sx, sy)));
                }
            }
        }
        check(true, what);
    }

    private static void gif() throws Exception {
        BufferedImage[] frames = {noise(301, 203, 1), noise(301, 203, 2), noise(301, 203, 3)};
        for (boolean interlaced : new boolean[] {false, true}) {
            byte[] file = animation(frames, interlaced);
            Gif full = new Gif(400, 400);
            Gif small = new Gif(73, 73);
            full.source(file, file.length, true);
            small.source(file, file.length, true);
            // Twice round.
            for (int i = 0; i < 7; i++) {
                check(full.next() && small.next(), "frame " + i);
                compare(frames[i % 3], full, "full size, frame " + i + " " + interlaced);
                compare(frames[i % 3], small, "small, frame " + i + " " + interlaced);
            }
            check(full.width() == 301 && full.height() == 203, "never larger than it is");
            equal(1, full.frame(), "the place of the frame, round the third time");
            check(small.width() == 73 && small.height() == 49, "fitted");
            check(!full.isStill() && full.delay() == 100, "moves");

            // As it arrives, a few bytes at a time.
            Gif arriving = new Gif(100, 100);
            int shown = 0;
            for (int length = 0; length < file.length; length += 997) {
                arriving.source(file, length, false);
                while (shown < 3 && arriving.next()) {
                    compare(frames[shown++], arriving, "arriving");
                }
            }
            arriving.source(file, file.length, false);
            while (shown < 3 && arriving.next()) {
                compare(frames[shown++], arriving, "arrived");
            }
            check(shown == 3 && arriving.next(), "round again once it is whole");
            compare(frames[0], arriving, "the first again");

            // Cut off for good: the frames there are go round.
            Gif cut = new Gif(100, 100);
            cut.source(file, file.length * 3 / 4, true);
            for (int i = 0; i < 6; i++) {
                check(cut.next(), "cut " + i);
                compare(frames[i % 2], cut, "cut off");
            }
        }
        byte[] one = animation(new BufferedImage[] {frames[0]}, false);
        Gif still = new Gif(50, 50);
        still.source(one, one.length, true);
        check(still.next() && !still.next() && still.isStill() && !still.next(), "one frame");

        // Rubbish ends quietly.
        java.util.Random random = new java.util.Random(9);
        byte[] file = animation(frames, false);
        for (int round = 0; round < 400; round++) {
            byte[] broken = file.clone();
            for (int i = random.nextInt(20); i >= 0; i--) {
                int at = round % 2 == 0 ? random.nextInt(900) : random.nextInt(broken.length);
                broken[at] = (byte) random.nextInt(256);
            }
            Gif gif = new Gif(60, 60);
            gif.source(broken, random.nextBoolean() ? broken.length
                    : random.nextInt(broken.length), true);
            for (int i = 0; i < 5 && gif.next(); i++) {
                // Only that nothing is thrown.
            }
        }
        check(true, "broken files");
        Gif not = new Gif(10, 10);
        not.source(new byte[100], 100, true);
        check(!not.next() && not.isStill(), "not a GIF");
    }

    private static void emoji() throws Exception {
        InputStream in = new FileInputStream("res/emoji/index.bin");
        EmojiSet set;
        try {
            set = EmojiSet.read(in);
        } finally {
            in.close();
        }
        check(set.size() > 1500, "pictures: " + set.size());
        matches(set, "a\ud83d\ude00b", 1, 2, true);
        matches(set, "\u2764\ufe0f!", 0, 2, true);
        matches(set, "\u2728", 0, 1, true);
        // A flag, a skin tone, and a family joined from several.
        matches(set, "\ud83c\udde9\ud83c\uddea.", 0, 4, true);
        matches(set, "\ud83d\udc4d\ud83c\udffd", 0, 4, true);
        matches(set, "\ud83d\udc68\u200d\ud83d\udc69\u200d\ud83d\udc67x", 0, 8, true);
        matches(set, "\ud83c\udff3\ufe0f\u200d\ud83c\udf08", 0, 6, true);
        // A mark left over shows as nothing.
        matches(set, "a\ufe0f", 1, 1, false);
        for (String plain : new String[] {"abc \u00a9\u00ae", "\u2013\u201e\u2026\u20ac",
            "\u2764\ufe0e", "\u4e2d\u6587", "\ud835\udc00", "\ud83d", "\ude00"}) {
            check(set.match(plain, 0) < 0, "left to the font: " + (int) plain.charAt(0));
        }
        check(EmojiSet.none().match("\ud83d\ude00", 0) < 0, "no pictures");
        java.util.Random random = new java.util.Random(4);
        for (int round = 0; round < 3000; round++) {
            char[] chars = new char[1 + random.nextInt(6)];
            for (int i = 0; i < chars.length; i++) {
                int kind = random.nextInt(4);
                chars[i] = (char) (kind == 0 ? 0xd800 + random.nextInt(0x800)
                        : kind == 1 ? 0x200d : kind == 2 ? 0xfe0f : random.nextInt(0x10000));
            }
            String s = new String(chars);
            for (int i = 0; i < s.length(); i++) {
                int match = set.match(s, i);
                if (match >= 0 && (EmojiSet.length(match) < 1
                        || i + EmojiSet.length(match) > s.length()
                        || EmojiSet.picture(match) >= set.size())) {
                    check(false, "out of bounds");
                }
            }
        }
        check(true, "any text");
    }

    private static void matches(EmojiSet set, String s, int at, int length, boolean drawn) {
        int match = set.match(s, at);
        check(match >= 0 && EmojiSet.length(match) == length
                && (EmojiSet.picture(match) >= 0) == drawn,
                "emoji of " + length + ": " + (match < 0 ? "none" : EmojiSet.length(match)));
    }

    // ---- the loader's thread ----

    /* Takes the pictures at these addresses, one after another. */
    private static final class Wanted implements Loader.Source, PictureTask.Receiver {
        final List<String> wanted = new ArrayList<String>();
        final List<String> got = new ArrayList<String>();
        final List<String> missed = new ArrayList<String>();
        final Cache cache = new Cache(10000, null);

        public synchronized Loader.Task next() {
            return wanted.isEmpty() ? null
                    : new PictureTask(wanted.get(0), wanted.get(0), cache, this);
        }

        public synchronized void got(String url, byte[] file) {
            wanted.remove(url);
            got.add(url + " " + new String(file));
            notifyAll();
        }

        public synchronized void missed(String url, Throwable why) {
            wanted.remove(url);
            missed.add(url);
            notifyAll();
        }

        synchronized void await(int count) throws InterruptedException {
            long until = System.currentTimeMillis() + 5000;
            while (got.size() + missed.size() < count) {
                check(System.currentTimeMillis() < until, "timed out");
                Checks.count--;
                wait(50);
            }
        }
    }

    private static void loader() throws Exception {
        ScriptedServer server = new ScriptedServer()
                .connection(ok("picture one"), ok("picture two"))
                .connection(ok("a gif host"), status("202 Accepted", ""))
                .connection(ok("after a rest"));
        Loader loader = new Loader(server, 0, 200);
        final int[] told = new int[1];
        loader.setListener(new Runnable() {
            public void run() {
                synchronized (told) {
                    told[0]++;
                }
            }
        });
        Wanted source = new Wanted();
        source.wanted.add("https://images.are.na/1");
        source.wanted.add("https://images.are.na/2");
        source.wanted.add("https://d2.cloudfront.net/3?x");
        source.wanted.add("https://d2.cloudfront.net/4");
        loader.want(source);
        source.await(4);
        check(server.dials == 2, "a connection for each server: " + server.dials);
        equal("[images.are.na, d2.cloudfront.net]", server.hosts.toString(), "hosts");
        equal("https://images.are.na/1 picture one", source.got.get(0), "first");
        equal(3, source.got.size(), "three arrived");
        equal("[https://d2.cloudfront.net/4]", source.missed.toString(),
                "a reply that is not the picture");
        check(server.requests.get(0).equals("GET /1 HTTP/1.1\r\nHost: images.are.na\r\n"
                + "User-Agent: " + ArenaApi.USER_AGENT + "\r\n\r\n"),
                "no token and no Accept: " + server.requests.get(0));
        for (int i = 0; i < 100 && server.closed < 2; i++) {
            Thread.sleep(20);
        }
        check(server.closed == 2, "unused connections are closed");
        synchronized (told) {
            check(told[0] >= 3, "listener told " + told[0]);
        }

        synchronized (source) {
            source.wanted.add("https://images.are.na/5");
        }
        loader.kick(source);
        source.await(5);
        check(server.dials == 3, "started again");

        // What was fetched lately is not asked for again.
        synchronized (source) {
            source.wanted.add("https://images.are.na/1");
        }
        loader.kick(source);
        source.await(6);
        check(server.requests.size() == 5, "from the cache");

        // An address that cannot be used fails like any other.
        synchronized (source) {
            source.wanted.add("ftp://x/y");
        }
        loader.kick(source);
        source.await(7);
        equal("ftp://x/y", source.missed.get(1), "bad address");

        // A source that has been let go is not asked.
        loader.release(source);
        synchronized (source) {
            source.wanted.add("https://images.are.na/6");
        }
        loader.kick(source);
        Thread.sleep(100);
        check(source.got.size() + source.missed.size() == 7, "released");
        loader.stop();
    }

    /* A task that runs out of memory is tried again once some has been freed. */
    private static void loaderShortOfMemory() throws Exception {
        ScriptedServer server = new ScriptedServer()
                .connection(ok("picture one"), ok("picture two"));
        server.shortages = 1;
        Loader loader = new Loader(server, 0, 5000);
        final int[] counts = new int[2];
        loader.setLowMemory(new Runnable() {
            public void run() {
                counts[0]++;
            }
        });
        loader.setReached(new Runnable() {
            public void run() {
                counts[1]++;
            }
        });
        Wanted source = new Wanted();
        source.wanted.add("https://images.are.na/1");
        loader.want(source);
        source.await(1);
        check(source.got.size() == 1 && counts[0] == 1, "tried again after freeing");
        // The second picture is fetched; the first again is only in the cache.
        synchronized (source) {
            source.wanted.add("https://images.are.na/2");
        }
        loader.kick(source);
        source.await(2);
        synchronized (source) {
            source.wanted.add("https://images.are.na/1");
        }
        loader.kick(source);
        source.await(3);
        Thread.sleep(50);
        equal(2, counts[1], "told of each reply, not of what the cache gave");

        // Twice in a row, and it counts as missed.
        loader.stop();
        server.shortages = 2;
        synchronized (source) {
            source.wanted.add("https://images.are.na/3");
        }
        loader.want(source);
        source.await(4);
        check(source.missed.size() == 1 && counts[0] == 2, "given up after one more try");
        loader.stop();
    }

    /* A thread ended by something unforeseen is replaced at the next call. */
    private static void loaderSurvives() throws Exception {
        ScriptedServer server = new ScriptedServer().connection(ok("picture one"));
        Loader loader = new Loader(server, 0, 5000);
        Thread.UncaughtExceptionHandler old = Thread.getDefaultUncaughtExceptionHandler();
        final Throwable[] thrown = new Throwable[1];
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread thread, Throwable e) {
                thrown[0] = e;
            }
        });
        try {
            loader.want(new Loader.Source() {
                public Loader.Task next() {
                    throw new IllegalStateException("unforeseen");
                }
            });
            for (int i = 0; i < 500 && thrown[0] == null; i++) {
                Thread.sleep(10);
            }
            check(thrown[0] != null, "the thread ended");
            Wanted source = new Wanted();
            source.wanted.add("https://images.are.na/1");
            loader.want(source);
            source.await(1);
            check(source.got.size() == 1, "served by a new one");
            loader.stop();
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(old);
        }
    }

    /* A server that never answers until its connection is closed. */
    private static final class Silent implements Dialer {
        int dials;
        int closed;

        public synchronized Link dial(String host, int port) {
            dials++;
            return new Link() {
                private boolean shut;

                public InputStream input() {
                    return new InputStream() {
                        public int read() throws IOException {
                            return await();
                        }

                        public int read(byte[] b, int off, int len) throws IOException {
                            return await();
                        }
                    };
                }

                private int await() throws IOException {
                    synchronized (Silent.this) {
                        while (!shut) {
                            try {
                                Silent.this.wait();
                            } catch (InterruptedException e) {
                                throw new IOException("interrupted");
                            }
                        }
                    }
                    throw new IOException("closed");
                }

                public OutputStream output() {
                    return new ByteArrayOutputStream();
                }

                public void expectTraffic(boolean expected) {
                }

                public void allowDelay(int milliseconds) {
                }

                public void close() {
                    synchronized (Silent.this) {
                        if (!shut) {
                            shut = true;
                            closed++;
                        }
                        Silent.this.notifyAll();
                    }
                }
            };
        }
    }

    private static void cancelling() throws Exception {
        Silent server = new Silent();
        Loader loader = new Loader(server, 0, 5000);
        Wanted first = new Wanted();
        first.wanted.add("https://images.are.na/1");
        loader.want(first);
        waitFor(server, 1, 0);
        loader.cancel(new Wanted());
        Thread.sleep(50);
        check(server.closed == 0, "another source's request goes on");
        loader.cancel(first);
        waitFor(server, 1, 1);
        Thread.sleep(100);
        check(first.missed.isEmpty() && server.dials == 1, "broken off, not failed or retried");

        // The next source is served at once.
        Wanted second = new Wanted();
        second.wanted.add("https://images.are.na/2");
        loader.want(second);
        waitFor(server, 2, 1);
        loader.stop();
        waitFor(server, 2, 2);
        Thread.sleep(100);
        check(second.missed.isEmpty() && server.dials == 2, "stopped");
    }

    private static void waitFor(Silent server, int dials, int closed)
            throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            synchronized (server) {
                if (server.dials == dials && server.closed == closed) {
                    break;
                }
            }
            Thread.sleep(10);
        }
        synchronized (server) {
            check(server.dials == dials && server.closed == closed,
                    "dials " + server.dials + " closed " + server.closed);
        }
    }
}
