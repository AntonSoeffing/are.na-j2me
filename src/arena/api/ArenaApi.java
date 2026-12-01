package arena.api;

import arena.json.JsonReader;
import arena.json.JsonWriter;
import arena.net.ByteBody;
import arena.net.HttpClient;
import arena.net.HttpResponse;
import arena.net.HttpStatusException;
import arena.net.ResponseHandler;
import java.io.IOException;
import java.util.Vector;

/** The parts of the Are.na v3 API in use. Replies are parsed as they arrive. */
public final class ArenaApi {
    public static final String HOST = "api.are.na";
    public static final String USER_AGENT = "ArenaJ2ME/0.7";
    /** Channels one block can be connected to at once. */
    public static final int MAX_CHANNELS = 20;
    /** The metadata key under which each block we create is marked. */
    public static final String MARK = "arena_j2me";

    private static final int PER_PAGE = 100;
    /* The API gives out no more than 10,000 results. */
    private static final int MAX_PAGES = 100;
    /* Blocks looked through for a mark. */
    private static final int RECENT = 40;
    /** Entries asked for at a time while browsing. */
    public static final int BROWSE_PAGE = 24;
    private static final int FOUND_CHANNELS = 50;
    /* Pages looked through for one block's connection to a channel. */
    private static final int MAX_LOOKED = 50;
    /** Where to search: the user's own, among those followed, or everywhere. */
    public static final int MINE = 0;
    public static final int NETWORK = 1;
    public static final int ALL = 2;
    private static final String[] SCOPES = {"my", "following", "all"};
    /* What is kept of one block's words and of its description. */
    private static final int MAX_BLOCK_TEXT = 8000;
    private static final int MAX_DESCRIPTION = 2000;
    private static final String HEX = "0123456789ABCDEF";
    private static final String JSON_BODY = "Content-Type: application/json\r\n";
    private static final ResponseHandler IGNORE = new ResponseHandler() {
        public void handle(HttpResponse response) {
        }
    };

    private final HttpClient http;
    private final String headers;
    /* Without compression, so that the reason for a refusal can be read. */
    private final String plainHeaders;

    /** @param token an access token with no spaces or control characters */
    public ArenaApi(HttpClient http, String token) {
        this.http = http;
        plainHeaders = "User-Agent: " + USER_AGENT + "\r\n"
                + "Authorization: Bearer " + token + "\r\n"
                + "Accept: application/json\r\n";
        headers = plainHeaders + "Accept-Encoding: gzip\r\n";
    }

    public User me() throws IOException {
        final User[] result = new User[1];
        http.get("/v3/me", headers, new ResponseHandler() {
            public void handle(HttpResponse response) throws IOException {
                JsonReader json = new JsonReader(response.body());
                long id = 0;
                String name = "";
                json.beginObject();
                while (json.hasNext()) {
                    String key = json.nextName();
                    if (key.equals("id")) {
                        id = json.nextLong();
                    } else if (key.equals("name")) {
                        name = text(json);
                    } else {
                        json.skipValue();
                    }
                }
                json.endObject();
                json.expectEnd();
                if (id <= 0) {
                    throw new IOException("No user in reply");
                }
                result[0] = new User(id, name);
            }
        });
        return result[0];
    }

    /** A cheap request, to learn whether the connection still works. */
    public void ping() throws IOException {
        http.get("/v3/ping", headers, IGNORE);
    }

    /** Asks where to upload one file. */
    public Upload presign(String filename, String contentType) throws IOException {
        byte[] body = new JsonWriter().beginObject().name("files").beginArray()
                .beginObject().name("filename").value(filename)
                .name("content_type").value(contentType).endObject()
                .endArray().endObject().toBytes();
        final Upload[] result = new Upload[1];
        // Asking twice only makes a second address that goes unused.
        http.send("POST", "/v3/uploads/presign", headers + JSON_BODY, new ByteBody(body),
                true, null, new ResponseHandler() {
            public void handle(HttpResponse response) throws IOException {
                result[0] = upload(new JsonReader(response.body()));
            }
        });
        return result[0];
    }

    /**
     * Creates one block and connects it to the channels. Not repeated: after an
     * UnconfirmedException, ask hasBlock() before trying again.
     *
     * @param value    the text, or the URL of an uploaded file
     * @param title    may be empty
     * @param description may be empty
     * @param mark     stored with the block, so that hasBlock() can find it
     * @param channels from 1 to MAX_CHANNELS channel ids
     */
    public void createBlock(String value, String title, String description, String mark,
            long[] channels) throws IOException {
        JsonWriter json = new JsonWriter().beginObject().name("value").value(value);
        if (title.length() > 0) {
            json.name("title").value(title);
        }
        if (description.length() > 0) {
            json.name("description").value(description);
        }
        json.name("metadata").beginObject().name(MARK).value(mark).endObject();
        json.name("channels").beginArray();
        for (int i = 0; i < channels.length; i++) {
            json.beginObject().name("id").value(channels[i]).endObject();
        }
        json.endArray().endObject();
        http.send("POST", "/v3/blocks", headers + JSON_BODY, new ByteBody(json.toBytes()),
                false, null, IGNORE);
    }

    /**
     * Creates a channel owned by the user. Not repeated: after an
     * UnconfirmedException, ask findChannel() before trying again.
     *
     * @param visibility Channel.OPEN, CLOSED or PRIVATE
     * @param mark       stored with the channel, so that findChannel() can find it
     */
    public Channel createChannel(String title, int visibility, String mark) throws IOException {
        byte[] body = new JsonWriter().beginObject().name("title").value(title)
                .name("visibility").value(visibility == Channel.OPEN ? "public"
                        : visibility == Channel.CLOSED ? "closed" : "private")
                .name("metadata").beginObject().name(MARK).value(mark).endObject()
                .endObject().toBytes();
        final Channel[] result = new Channel[1];
        http.send("POST", "/v3/channels", headers + JSON_BODY, new ByteBody(body), false, null,
                new ResponseHandler() {
            public void handle(HttpResponse response) throws IOException {
                JsonReader json = new JsonReader(response.body());
                result[0] = channel(json, null, null, null);
                json.expectEnd();
                if (result[0] == null) {
                    throw new IOException("No channel in reply");
                }
            }
        });
        return result[0];
    }

    /** The user's channel that carries this mark, or null if there is none. */
    public Channel findChannel(long userId, String mark) throws IOException {
        int page = 1;
        ChannelPage result;
        do {
            result = channels(userId, page++, mark);
        } while (result.marked == null && result.hasMore && page <= MAX_PAGES);
        return result.marked;
    }

    /** Whether one of the newest blocks in the channel carries this mark. */
    public boolean hasBlock(long channelId, final String mark) throws IOException {
        final boolean[] found = new boolean[1];
        String path = "/v3/channels/" + channelId + "/contents?per=" + RECENT
                + "&sort=created_at_desc";
        http.get(path, headers, new ResponseHandler() {
            public void handle(HttpResponse response) throws IOException {
                found[0] = containsMark(new JsonReader(response.body()), mark);
            }
        });
        return found[0];
    }

    /**
     * One page of what is in a channel, the top of the channel first.
     *
     * @param page counted from 1
     */
    public EntryPage contents(long channelId, int page) throws IOException {
        return entries("/v3/channels/" + channelId + "/contents?per=" + BROWSE_PAGE + "&page="
                + page + "&sort=position_desc");
    }

    /**
     * One page of the blocks that match. Searching needs Are.na Premium.
     *
     * @param scope  MINE, NETWORK or ALL
     * @param newest newest first, or else the best match first
     * @param page   counted from 1
     */
    public EntryPage searchBlocks(String query, int scope, boolean newest, int page)
            throws IOException {
        return entries("/v3/search?query=" + encode(query) + "&type=Block&scope=" + SCOPES[scope]
                + "&sort=" + (newest ? "created_at_desc" : "score_desc") + "&per=" + BROWSE_PAGE
                + "&page=" + page);
    }

    /**
     * One page of the channels that match. Searching needs Are.na Premium.
     *
     * @param query   words, or empty for every channel, recently changed first
     * @param scope   MINE, NETWORK or ALL
     * @param addable only those the user may add to
     * @param page    counted from 1
     */
    public ChannelPage searchChannels(String query, int scope, final boolean addable, int page)
            throws IOException {
        String path = "/v3/search?query=" + (query.length() > 0 ? encode(query) : "*")
                + "&type=Channel&scope=" + SCOPES[scope]
                + (query.length() > 0 ? "" : "&sort=updated_at_desc")
                + "&per=" + FOUND_CHANNELS + "&page=" + page;
        return channelsAt(path, addable);
    }

    /**
     * One page of the channels the user has connected a block to.
     *
     * @param page counted from 1
     */
    public ChannelPage connections(long blockId, int page) throws IOException {
        return channelsAt("/v3/blocks/" + blockId + "/connections?filter=OWN&per=" + PER_PAGE
                + "&page=" + page, false);
    }

    /**
     * The id of a block's connection to a channel, or 0 if it is not in it. The
     * channel's contents are looked through for it, the top first.
     */
    public long findConnection(long channelId, long blockId) throws IOException {
        for (int page = 1; page <= MAX_LOOKED; page++) {
            EntryPage result = entries("/v3/channels/" + channelId + "/contents?per=" + PER_PAGE
                    + "&page=" + page + "&sort=position_desc");
            for (int i = 0; i < result.entries.size(); i++) {
                Entry entry = (Entry) result.entries.elementAt(i);
                if (entry.id == blockId && entry.kind != Entry.CHANNEL) {
                    if (entry.connection == 0) {
                        throw new IOException("The connection has no id");
                    }
                    return entry.connection;
                }
            }
            if (!result.hasMore) {
                return 0;
            }
        }
        throw new IOException("The channel is too long to look through");
    }

    /**
     * Takes a block out of a channel. The block itself stays.
     *
     * @return false if there is no such connection
     */
    public boolean disconnect(long connectionId) throws IOException {
        try {
            http.send("DELETE", "/v3/connections/" + connectionId, plainHeaders, null, true, null,
                    IGNORE);
            return true;
        } catch (HttpStatusException e) {
            if (e.status != 404) {
                throw e;
            }
            return false;
        }
    }

    /**
     * One page of the channels a block is in, the latest first.
     *
     * @param page counted from 1
     */
    public ChannelPage blockChannels(long blockId, int page) throws IOException {
        return channelsAt("/v3/blocks/" + blockId + "/connections?per=" + BROWSE_PAGE + "&page="
                + page + "&sort=created_at_desc", false);
    }

    /**
     * One page of the channels a channel is in, the latest first.
     *
     * @param page counted from 1
     */
    public ChannelPage parentChannels(long channelId, int page) throws IOException {
        return channelsAt("/v3/channels/" + channelId + "/connections?per=" + BROWSE_PAGE
                + "&page=" + page + "&sort=created_at_desc", false);
    }

    /** What a channel's page says about it, but for the number of followers. */
    public ChannelInfo channelInfo(long channelId) throws IOException {
        final ChannelInfo[] result = new ChannelInfo[1];
        http.get("/v3/channels/" + channelId, headers, new ResponseHandler() {
            public void handle(HttpResponse response) throws IOException {
                result[0] = channelInfo(new JsonReader(response.body()));
            }
        });
        return result[0];
    }

    /** How many follow a channel. */
    public int followers(long channelId) throws IOException {
        final int[] result = new int[1];
        // One is asked for: it is the count that is wanted.
        http.get("/v3/channels/" + channelId + "/followers?per=1", headers,
                new ResponseHandler() {
            public void handle(HttpResponse response) throws IOException {
                result[0] = totalCount(new JsonReader(response.body()));
            }
        });
        return result[0];
    }

    static int totalCount(JsonReader json) throws IOException {
        int total = -1;
        json.beginObject();
        while (json.hasNext()) {
            if (json.nextName().equals("meta") && json.peek() == JsonReader.OBJECT) {
                json.beginObject();
                while (json.hasNext()) {
                    if (json.nextName().equals("total_count")) {
                        total = (int) json.nextLong();
                    } else {
                        json.skipValue();
                    }
                }
                json.endObject();
            } else {
                json.skipValue();
            }
        }
        json.endObject();
        json.expectEnd();
        if (total < 0) {
            throw new IOException("No count in reply");
        }
        return total;
    }

    static ChannelInfo channelInfo(JsonReader json) throws IOException {
        ChannelInfo info = new ChannelInfo();
        boolean channel = false;
        json.beginObject();
        while (json.hasNext()) {
            String key = json.nextName();
            if (key.equals("type")) {
                channel = "Channel".equals(json.nextStringOrNull());
            } else if (key.equals("title")) {
                info.title = cut(text(json), MAX_DESCRIPTION);
            } else if (key.equals("description")) {
                info.description = cut(member(json, "plain"), MAX_DESCRIPTION);
            } else if (key.equals("owner")) {
                info.owner = member(json, "name");
            } else if (key.equals("visibility")) {
                info.visibility = visibility(text(json));
            } else if (key.equals("created_at")) {
                info.created = Timestamp.parse(json.nextStringOrNull());
            } else if (key.equals("updated_at")) {
                info.updated = Timestamp.parse(json.nextStringOrNull());
            } else if (key.equals("counts") && json.peek() == JsonReader.OBJECT) {
                json.beginObject();
                while (json.hasNext()) {
                    String name = json.nextName();
                    if (name.equals("blocks")) {
                        info.blocks = (int) json.nextLong();
                    } else if (name.equals("channels")) {
                        info.channels = (int) json.nextLong();
                    } else if (name.equals("collaborators")) {
                        info.collaborators = (int) json.nextLong();
                    } else {
                        json.skipValue();
                    }
                }
                json.endObject();
            } else {
                json.skipValue();
            }
        }
        json.endObject();
        json.expectEnd();
        if (!channel) {
            throw new IOException("No channel in reply");
        }
        return info;
    }

    private ChannelPage channelsAt(String path, final boolean addable) throws IOException {
        final ChannelPage[] result = new ChannelPage[1];
        http.get(path, headers, new ResponseHandler() {
            public void handle(HttpResponse response) throws IOException {
                result[0] = foundChannels(new JsonReader(response.body()), addable);
            }
        });
        return result[0];
    }

    /**
     * Connects an existing block to one more channel. One that is there already
     * counts as done, so this can safely be asked for again.
     */
    public void connect(long blockId, long channelId) throws IOException {
        byte[] body = new JsonWriter().beginObject().name("connectable_id").value(blockId)
                .name("connectable_type").value("Block")
                .name("channel_ids").beginArray().value(channelId).endArray()
                .endObject().toBytes();
        try {
            http.send("POST", "/v3/connections", plainHeaders + JSON_BODY, new ByteBody(body),
                    true, null, IGNORE);
        } catch (HttpStatusException e) {
            // "... Channel Connections must be unique within the scope of a channel"
            if (e.status != 422 || e.detail.indexOf("must be unique") < 0) {
                throw e;
            }
        }
    }

    private EntryPage entries(String path) throws IOException {
        final EntryPage[] result = new EntryPage[1];
        http.get(path, headers, new ResponseHandler() {
            public void handle(HttpResponse response) throws IOException {
                result[0] = entryPage(new JsonReader(response.body()));
            }
        });
        return result[0];
    }

    /** Text as it may stand in the query of an address. */
    static String encode(String text) throws IOException {
        byte[] bytes = text.getBytes("UTF-8");
        StringBuffer out = new StringBuffer(bytes.length);
        for (int i = 0; i < bytes.length; i++) {
            int c = bytes[i] & 255;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '.' || c == '_' || c == '~') {
                out.append((char) c);
            } else {
                out.append('%').append(HEX.charAt(c >> 4)).append(HEX.charAt(c & 15));
            }
        }
        return out.toString();
    }

    static EntryPage entryPage(JsonReader json) throws IOException {
        EntryPage page = new EntryPage();
        boolean data = false;
        boolean meta = false;
        json.beginObject();
        while (json.hasNext()) {
            String key = json.nextName();
            if (key.equals("data")) {
                data = true;
                json.beginArray();
                while (json.hasNext()) {
                    Entry entry = entry(json);
                    if (entry != null) {
                        page.entries.addElement(entry);
                    }
                }
                json.endArray();
            } else if (key.equals("meta")) {
                meta = true;
                json.beginObject();
                while (json.hasNext()) {
                    String name = json.nextName();
                    if (name.equals("has_more_pages")) {
                        page.hasMore = json.nextBoolean();
                    } else if (name.equals("total_count")) {
                        page.total = (int) json.nextLong();
                    } else {
                        json.skipValue();
                    }
                }
                json.endObject();
            } else {
                json.skipValue();
            }
        }
        json.endObject();
        json.expectEnd();
        if (!data || !meta) {
            throw new IOException("No contents in reply");
        }
        return page;
    }

    /* Null for anything that is neither a block nor a channel. */
    private static Entry entry(JsonReader json) throws IOException {
        Entry entry = new Entry();
        String type = null;
        String slug = "";
        String owner = "";
        int visibility = Channel.PRIVATE;
        int contents = 0;
        long updated = 0;
        json.beginObject();
        while (json.hasNext()) {
            String key = json.nextName();
            if (key.equals("id")) {
                entry.id = json.nextLong();
            } else if (key.equals("type")) {
                type = json.nextStringOrNull();
            } else if (key.equals("title")) {
                entry.title = cut(text(json), MAX_DESCRIPTION);
            } else if (key.equals("content")) {
                entry.text = cut(member(json, "plain"), MAX_BLOCK_TEXT);
            } else if (key.equals("description")) {
                entry.description = cut(member(json, "plain"), MAX_DESCRIPTION);
            } else if (key.equals("source")) {
                entry.source = cut(member(json, "url"), MAX_DESCRIPTION);
            } else if (key.equals("image") && json.peek() == JsonReader.OBJECT) {
                json.beginObject();
                while (json.hasNext()) {
                    if (json.nextName().equals("small")) {
                        entry.picture = member(json, "src");
                    } else {
                        json.skipValue();
                    }
                }
                json.endObject();
            } else if (key.equals("attachment") && json.peek() == JsonReader.OBJECT) {
                json.beginObject();
                while (json.hasNext()) {
                    String name = json.nextName();
                    if (name.equals("filename")) {
                        entry.filename = text(json);
                    } else if (name.equals("file_size") && json.peek() == JsonReader.NUMBER) {
                        entry.fileSize = json.nextLong();
                    } else {
                        json.skipValue();
                    }
                }
                json.endObject();
            } else if (key.equals("user")) {
                entry.author = member(json, "name");
            } else if (key.equals("owner")) {
                owner = member(json, "name");
            } else if (key.equals("created_at")) {
                entry.created = Timestamp.parse(json.nextStringOrNull());
            } else if (key.equals("updated_at")) {
                updated = Timestamp.parse(json.nextStringOrNull());
            } else if (key.equals("slug")) {
                slug = text(json);
            } else if (key.equals("visibility")) {
                visibility = visibility(text(json));
            } else if (key.equals("counts") && json.peek() == JsonReader.OBJECT) {
                contents = contentCount(json);
            } else if (key.equals("connection") && json.peek() == JsonReader.OBJECT) {
                json.beginObject();
                while (json.hasNext()) {
                    if (json.nextName().equals("id")) {
                        entry.connection = json.nextLong();
                    } else {
                        json.skipValue();
                    }
                }
                json.endObject();
            } else {
                json.skipValue();
            }
        }
        json.endObject();
        int kind = kind(type);
        if (entry.id <= 0 || kind < 0) {
            return null;
        }
        entry.kind = kind;
        // Links come with the text of their page, which is not shown.
        if (kind != Entry.TEXT) {
            entry.text = "";
        }
        if (kind == Entry.CHANNEL) {
            entry.channel = new Channel(entry.id, entry.title, slug, visibility, contents,
                    updated);
            entry.author = owner;
        }
        return entry;
    }

    private static int kind(String type) {
        String[] names = {"Text", "Image", "Link", "Attachment", "Embed", "PendingBlock",
            "Channel"};
        for (int i = 0; i < names.length; i++) {
            if (names[i].equals(type)) {
                return i;
            }
        }
        return -1;
    }

    /* One string out of an object, or empty if either is absent. */
    private static String member(JsonReader json, String wanted) throws IOException {
        if (json.peek() != JsonReader.OBJECT) {
            json.skipValue();
            return "";
        }
        String found = "";
        json.beginObject();
        while (json.hasNext()) {
            if (json.nextName().equals(wanted) && json.peek() == JsonReader.STRING) {
                found = json.nextString();
            } else {
                json.skipValue();
            }
        }
        json.endObject();
        return found;
    }

    private static String cut(String s, int length) {
        return s.length() <= length ? s : s.substring(0, length) + "...";
    }

    /** @param addable leaves out those the user may not add to */
    static ChannelPage foundChannels(JsonReader json, boolean addable) throws IOException {
        ChannelPage page = new ChannelPage();
        boolean data = false;
        json.beginObject();
        while (json.hasNext()) {
            String key = json.nextName();
            if (key.equals("data")) {
                data = true;
                json.beginArray();
                while (json.hasNext()) {
                    boolean[] may = new boolean[1];
                    Channel channel = channel(json, null, null, may);
                    if (channel != null && (may[0] || !addable)) {
                        page.channels.addElement(channel);
                    }
                }
                json.endArray();
            } else if (key.equals("meta") && json.peek() == JsonReader.OBJECT) {
                json.beginObject();
                while (json.hasNext()) {
                    String name = json.nextName();
                    if (name.equals("has_more_pages")) {
                        page.hasMore = json.nextBoolean();
                    } else if (name.equals("total_count")) {
                        page.total = (int) json.nextLong();
                    } else {
                        json.skipValue();
                    }
                }
                json.endObject();
            } else {
                json.skipValue();
            }
        }
        json.endObject();
        json.expectEnd();
        if (!data) {
            throw new IOException("No channels in reply");
        }
        return page;
    }

    static Upload upload(JsonReader json) throws IOException {
        String url = null;
        String key = null;
        json.beginObject();
        while (json.hasNext()) {
            if (!json.nextName().equals("files")) {
                json.skipValue();
                continue;
            }
            json.beginArray();
            while (json.hasNext()) {
                json.beginObject();
                while (json.hasNext()) {
                    String name = json.nextName();
                    if (name.equals("upload_url")) {
                        url = text(json);
                    } else if (name.equals("key")) {
                        key = text(json);
                    } else {
                        json.skipValue();
                    }
                }
                json.endObject();
            }
            json.endArray();
        }
        json.endObject();
        json.expectEnd();
        if (url == null || key == null) {
            throw new IOException("No upload address in reply");
        }
        return new Upload(url, key);
    }

    static boolean containsMark(JsonReader json, String mark) throws IOException {
        boolean found = false;
        boolean data = false;
        json.beginObject();
        while (json.hasNext()) {
            if (!json.nextName().equals("data")) {
                json.skipValue();
                continue;
            }
            data = true;
            json.beginArray();
            while (json.hasNext()) {
                json.beginObject();
                while (json.hasNext()) {
                    if (json.nextName().equals("metadata")) {
                        found |= marked(json, mark);
                    } else {
                        json.skipValue();
                    }
                }
                json.endObject();
            }
            json.endArray();
        }
        json.endObject();
        json.expectEnd();
        if (!data) {
            throw new IOException("No contents in reply");
        }
        return found;
    }

    /**
     * One page of the channels the user owns, in the server's default order. Its
     * sort parameter is not used: here it sorts the opposite way to its name
     * (seen 2026-11-30).
     *
     * @param page counted from 1
     */
    public ChannelPage channels(long userId, int page) throws IOException {
        return channels(userId, page, null);
    }

    private ChannelPage channels(long userId, int page, final String mark) throws IOException {
        final ChannelPage[] result = new ChannelPage[1];
        String path = "/v3/users/" + userId + "/contents?type=Channel&per=" + PER_PAGE + "&page=" + page;
        http.get(path, headers, new ResponseHandler() {
            public void handle(HttpResponse response) throws IOException {
                result[0] = channelPage(new JsonReader(response.body()), mark);
            }
        });
        return result[0];
    }

    static ChannelPage channelPage(JsonReader json) throws IOException {
        return channelPage(json, null);
    }

    private static ChannelPage channelPage(JsonReader json, String mark) throws IOException {
        ChannelPage page = new ChannelPage();
        boolean data = false;
        boolean meta = false;
        json.beginObject();
        while (json.hasNext()) {
            String key = json.nextName();
            if (key.equals("data")) {
                data = true;
                json.beginArray();
                while (json.hasNext()) {
                    Channel channel = channel(json, mark, page, null);
                    if (channel != null) {
                        page.channels.addElement(channel);
                    }
                }
                json.endArray();
            } else if (key.equals("meta")) {
                meta = true;
                json.beginObject();
                while (json.hasNext()) {
                    String name = json.nextName();
                    if (name.equals("has_more_pages")) {
                        page.hasMore = json.nextBoolean();
                    } else if (name.equals("total_count")) {
                        page.total = (int) json.nextLong();
                    } else {
                        json.skipValue();
                    }
                }
                json.endObject();
            } else {
                json.skipValue();
            }
        }
        json.endObject();
        json.expectEnd();
        if (!data || !meta) {
            throw new IOException("No channel list in reply");
        }
        return page;
    }

    /*
     * Null for anything in the list that is not a channel. A channel that
     * carries the mark, if one is asked for, is also noted in the page. Whether
     * the user may add to it is put into addable[0], if that is asked for.
     */
    private static Channel channel(JsonReader json, String mark, ChannelPage page,
            boolean[] addable) throws IOException {
        boolean wanted = false;
        long id = 0;
        String type = null;
        String title = "";
        String slug = "";
        // A visibility we do not know is shown as the most careful one.
        int visibility = Channel.PRIVATE;
        int contents = 0;
        long updated = 0;
        json.beginObject();
        while (json.hasNext()) {
            String key = json.nextName();
            if (key.equals("id")) {
                id = json.nextLong();
            } else if (key.equals("type")) {
                type = json.nextStringOrNull();
            } else if (key.equals("title")) {
                title = text(json);
            } else if (key.equals("slug")) {
                slug = text(json);
            } else if (key.equals("visibility")) {
                visibility = visibility(text(json));
            } else if (key.equals("can") && addable != null
                    && json.peek() == JsonReader.OBJECT) {
                json.beginObject();
                while (json.hasNext()) {
                    if (json.nextName().equals("add_to") && json.peek() == JsonReader.BOOLEAN) {
                        addable[0] = json.nextBoolean();
                    } else {
                        json.skipValue();
                    }
                }
                json.endObject();
            } else if (key.equals("metadata") && mark != null) {
                wanted = marked(json, mark);
            } else if (key.equals("updated_at")) {
                updated = Timestamp.parse(json.nextStringOrNull());
            } else if (key.equals("counts") && json.peek() == JsonReader.OBJECT) {
                contents = contentCount(json);
            } else {
                json.skipValue();
            }
        }
        json.endObject();
        if (id <= 0 || !"Channel".equals(type)) {
            return null;
        }
        Channel channel = new Channel(id, title, slug, visibility, contents, updated);
        if (wanted) {
            page.marked = channel;
        }
        return channel;
    }

    /* A visibility we do not know is shown as the most careful one. */
    private static int visibility(String name) {
        return name.equals("public") ? Channel.OPEN
                : name.equals("closed") ? Channel.CLOSED : Channel.PRIVATE;
    }

    private static int contentCount(JsonReader json) throws IOException {
        int contents = 0;
        json.beginObject();
        while (json.hasNext()) {
            if (json.nextName().equals("contents")) {
                contents = (int) json.nextLong();
            } else {
                json.skipValue();
            }
        }
        json.endObject();
        return contents;
    }

    /* Reads a metadata value and says whether it holds this mark. */
    private static boolean marked(JsonReader json, String mark) throws IOException {
        if (json.peek() != JsonReader.OBJECT) {
            json.skipValue();
            return false;
        }
        boolean found = false;
        json.beginObject();
        while (json.hasNext()) {
            if (json.nextName().equals(MARK) && json.peek() == JsonReader.STRING) {
                found |= json.nextString().equals(mark);
            } else {
                json.skipValue();
            }
        }
        json.endObject();
        return found;
    }

    private static String text(JsonReader json) throws IOException {
        String s = json.nextStringOrNull();
        return s == null ? "" : s;
    }
}
