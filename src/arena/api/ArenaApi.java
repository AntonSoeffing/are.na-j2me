package arena.api;

import arena.json.JsonReader;
import arena.json.JsonWriter;
import arena.net.ByteBody;
import arena.net.HttpClient;
import arena.net.HttpResponse;
import arena.net.ResponseHandler;
import java.io.IOException;

/** The parts of the Are.na v3 API in use. Replies are parsed as they arrive. */
public final class ArenaApi {
    public static final String HOST = "api.are.na";
    public static final String USER_AGENT = "ArenaJ2ME/0.4";
    /** Channels one block can be connected to at once. */
    public static final int MAX_CHANNELS = 20;
    /** The metadata key under which each block we create is marked. */
    public static final String MARK = "arena_j2me";

    private static final int PER_PAGE = 100;
    /* The API gives out no more than 10,000 results. */
    private static final int MAX_PAGES = 100;
    /* Blocks looked through for a mark. */
    private static final int RECENT = 40;
    private static final String JSON_BODY = "Content-Type: application/json\r\n";
    private static final ResponseHandler IGNORE = new ResponseHandler() {
        public void handle(HttpResponse response) {
        }
    };

    private final HttpClient http;
    private final String headers;

    /** @param token an access token with no spaces or control characters */
    public ArenaApi(HttpClient http, String token) {
        this.http = http;
        headers = "User-Agent: " + USER_AGENT + "\r\n"
                + "Authorization: Bearer " + token + "\r\n"
                + "Accept: application/json\r\n"
                + "Accept-Encoding: gzip\r\n";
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
                result[0] = channel(json, null, null);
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
                    Channel channel = channel(json, mark, page);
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
     * carries the mark, if one is asked for, is also noted in the page.
     */
    private static Channel channel(JsonReader json, String mark, ChannelPage page)
            throws IOException {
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
                String v = text(json);
                if (v.equals("public")) {
                    visibility = Channel.OPEN;
                } else if (v.equals("closed")) {
                    visibility = Channel.CLOSED;
                }
            } else if (key.equals("metadata") && mark != null) {
                wanted = marked(json, mark);
            } else if (key.equals("updated_at")) {
                updated = Timestamp.parse(json.nextStringOrNull());
            } else if (key.equals("counts") && json.peek() == JsonReader.OBJECT) {
                json.beginObject();
                while (json.hasNext()) {
                    if (json.nextName().equals("contents")) {
                        contents = (int) json.nextLong();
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
        if (id <= 0 || !"Channel".equals(type)) {
            return null;
        }
        Channel channel = new Channel(id, title, slug, visibility, contents, updated);
        if (wanted) {
            page.marked = channel;
        }
        return channel;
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
