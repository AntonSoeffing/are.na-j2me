package arena.sync;

import arena.api.Address;
import arena.net.HttpClient;
import arena.net.HttpResponse;
import arena.net.ResponseHandler;
import java.io.IOException;
import java.io.InputStream;

/**
 * Fetches a whole animated picture, handing it over as it arrives so that it can
 * start to move before it is all here. One that is too long is cut off.
 */
public final class AnimationTask implements Loader.Task {
    /* More is handed over after this many new bytes. */
    private static final int STEP = 16 * 1024;
    /* Stored under the address with this before it, apart from the first frame. */
    private static final String PREFIX = "anim:";

    /** Who wants the animation. Told on the loader's thread. */
    public interface Receiver {
        /**
         * The file as far as it is here. The bytes already given do not change.
         *
         * @param finished no more will come
         * @return false if the rest is not wanted
         */
        boolean more(String url, byte[] file, int length, boolean finished);

        void missed(String url, Throwable why);
    }

    private final String url;
    private final String address;
    private final Cache cache;
    private final int limit;
    private final Receiver receiver;

    /**
     * @param url     the address Are.na offered, by which the picture is known
     * @param address where to fetch it: the same, or PictureAddress's
     * @param limit   the most bytes to fetch
     */
    public AnimationTask(String url, String address, Cache cache, int limit,
            Receiver receiver) {
        this.url = url;
        this.address = address;
        this.cache = cache;
        this.limit = limit;
        this.receiver = receiver;
    }

    public String host() {
        return PictureTask.host(address);
    }

    public void run(HttpClient http) throws Exception {
        byte[] stored = cache.get(PREFIX + address);
        if (stored != null) {
            receiver.more(url, stored, Math.min(stored.length, limit), true);
            return;
        }
        final boolean[] arrived = new boolean[1];
        http.get(Address.path(address), PictureTask.HEADERS, new ResponseHandler() {
            public void handle(HttpResponse response) throws IOException {
                if (response.status == 200) {
                    arrived[0] = read(response.body(), response.length);
                }
            }
        });
        if (!arrived[0]) {
            throw new PictureTask.NoPicture();
        }
    }

    /* @return whether anything came */
    private boolean read(InputStream in, int expected) throws IOException {
        int room = expected >= 0 && expected < limit ? expected : limit;
        byte[] file = new byte[room];
        int length = 0;
        int given = 0;
        boolean whole = false;
        while (length < room) {
            int n = in.read(file, length, Math.min(room - length, 4096));
            if (n < 0) {
                whole = true;
                break;
            }
            length += n;
            if (length - given >= STEP && length < room) {
                given = length;
                if (!receiver.more(url, file, length, false)) {
                    return true;
                }
            }
        }
        if (length == 0) {
            return false;
        }
        whole |= length == expected;
        if (whole) {
            byte[] exact = file;
            if (length < file.length) {
                exact = new byte[length];
                System.arraycopy(file, 0, exact, 0, length);
            }
            cache.put(PREFIX + address, exact);
        }
        receiver.more(url, file, length, true);
        return true;
    }

    public void failed(Throwable why) {
        if (!PictureTask.refused(url, address, why)) {
            receiver.missed(url, why);
        }
    }
}
