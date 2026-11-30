package arena.api;

import arena.json.JsonReader;
import arena.net.HttpClient;
import arena.net.HttpResponse;
import arena.net.ResponseHandler;
import java.io.IOException;

/** The parts of the Are.na v3 API in use. Replies are parsed as they arrive. */
public final class ArenaApi {
    public static final String HOST = "api.are.na";
    public static final String USER_AGENT = "ArenaJ2ME/0.1";
    private static final int PER_PAGE = 100;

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

    /**
     * One page of the channels the user owns, in the server's default order. Its
     * sort parameter is not used: here it sorts the opposite way to its name
     * (seen 2026-11-30).
     *
     * @param page counted from 1
     */
    public ChannelPage channels(long userId, int page) throws IOException {
        final ChannelPage[] result = new ChannelPage[1];
        String path = "/v3/users/" + userId + "/contents?type=Channel&per=" + PER_PAGE + "&page=" + page;
        http.get(path, headers, new ResponseHandler() {
            public void handle(HttpResponse response) throws IOException {
                result[0] = channelPage(new JsonReader(response.body()));
            }
        });
        return result[0];
    }

    static ChannelPage channelPage(JsonReader json) throws IOException {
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
                    Channel channel = channel(json);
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

    /* Null for anything in the list that is not a channel. */
    private static Channel channel(JsonReader json) throws IOException {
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
        return new Channel(id, title, slug, visibility, contents, updated);
    }

    private static String text(JsonReader json) throws IOException {
        String s = json.nextStringOrNull();
        return s == null ? "" : s;
    }
}
