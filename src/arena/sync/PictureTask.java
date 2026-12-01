package arena.sync;

import arena.api.Address;
import arena.api.ArenaApi;
import arena.api.PictureAddress;
import arena.media.WebPicture;
import arena.net.HttpClient;
import arena.net.HttpResponse;
import arena.net.HttpStatusException;
import arena.net.ResponseHandler;
import java.io.IOException;

/**
 * Fetches the file of one picture, unless it was fetched lately; of an animated
 * one only the first frame. The picture servers are never sent the token.
 */
public final class PictureTask implements Loader.Task {
    /* No Accept header: asked for WebP, the server would send it. The name is
     * needed, as some clients' names are turned away. */
    static final String HEADERS = "User-Agent: " + ArenaApi.USER_AGENT + "\r\n";

    /** Who wants the picture. Told on the loader's thread. */
    public interface Receiver {
        /** @param url the address the picture is known by */
        void got(String url, byte[] file);

        void missed(String url, Throwable why);
    }

    private final String url;
    private final String address;
    private final Cache cache;
    private final Receiver receiver;

    /**
     * @param url     the address Are.na offered, by which the picture is known
     * @param address where to fetch it: the same, or PictureAddress's
     */
    public PictureTask(String url, String address, Cache cache, Receiver receiver) {
        this.url = url;
        this.address = address;
        this.cache = cache;
        this.receiver = receiver;
    }

    /**
     * Whether this is the address of a picture that may be animated. Are.na
     * serves a GIF only as the file that was uploaded.
     */
    public static boolean isAnimation(String url) {
        int end = url.indexOf('?');
        if (end < 0) {
            end = url.length();
        }
        return end >= 4 && url.substring(end - 4, end).toLowerCase().equals(".gif");
    }

    public String host() {
        return host(address);
    }

    static String host(String url) {
        try {
            return Address.host(url);
        } catch (IOException e) {
            // run() says what is wrong.
            return "";
        }
    }

    public void run(HttpClient http) throws Exception {
        byte[] file = cache.get(address);
        if (file == null) {
            final byte[][] result = new byte[1][];
            http.get(Address.path(address), HEADERS, new ResponseHandler() {
                public void handle(HttpResponse response) throws IOException {
                    result[0] = response.status == 200
                            ? WebPicture.read(response.body()) : null;
                }
            });
            file = result[0];
            if (file == null) {
                throw new NoPicture();
            }
            cache.put(address, file);
        }
        receiver.got(url, file);
    }

    public void failed(Throwable why) {
        if (!refused(url, address, why)) {
            receiver.missed(url, why);
        }
    }

    /*
     * Whether the server would not make what was asked for. Then nothing has been
     * missed yet: the source is asked again, and gets the offered address.
     */
    static boolean refused(String url, String address, Throwable why) {
        if (url.equals(address)
                || !(why instanceof HttpStatusException || why instanceof NoPicture)) {
            return false;
        }
        PictureAddress.refuse(url);
        return true;
    }

    /* The reply held no picture that can be used. */
    static final class NoPicture extends IOException {
        NoPicture() {
            super("No picture");
        }
    }
}
