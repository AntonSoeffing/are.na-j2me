package arena.desktop;

import arena.api.ArenaApi;
import arena.api.Entry;
import arena.api.PictureAddress;
import arena.net.Dialer;
import arena.net.HttpClient;
import arena.net.Link;
import arena.net.TlsDialer;
import arena.net.TransportFactory;
import arena.store.Account;
import arena.sync.Cache;
import arena.sync.ChannelDetails;
import arena.sync.ChannelResults;
import arena.sync.Connections;
import arena.sync.Feed;
import arena.sync.Loader;
import arena.sync.PictureTask;
import arena.sync.Uploader;
import arena.tls.PinnedVerifier;
import arena.tls.RandomSource;
import arena.tls.Transport;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Browses and searches with the phone's code and the account in the token file.
 * It reads the private channel are.na-j2me-test, which UploadSmoke fills, and
 * changes nothing: the one block it asks to connect is in that channel already.
 * Prints no token.
 *
 * usage: BrowseSmoke <token file>
 */
public final class BrowseSmoke {
    // Set ARENA_TEST_CHANNEL to the id of a private channel of yours.
    private static final long TEST_CHANNEL = System.getenv("ARENA_TEST_CHANNEL") != null
            ? Long.parseLong(System.getenv("ARENA_TEST_CHANNEL").trim()) : 6075269;

    private static int dials;

    public static void main(String[] args) throws Exception {
        final String token = Account.parseToken(
                java.nio.file.Files.readAllBytes(Paths.get(args[0])));
        if (token == null) {
            throw new IOException("no token in " + args[0]);
        }
        final SecureRandom secure = new SecureRandom();
        RandomSource random = new RandomSource() {
            public void nextBytes(byte[] out, int off, int len) {
                byte[] b = new byte[len];
                secure.nextBytes(b);
                System.arraycopy(b, 0, out, off, len);
            }
        };
        final Dialer tls = new TlsDialer(new TransportFactory() {
            public Transport newTransport() {
                return new JavaSocketTransport();
            }
        }, random, new PinnedVerifier(), 30000);
        Dialer counted = new Dialer() {
            public Link dial(String host, int port) throws IOException {
                dials++;
                System.out.println("  connecting to " + host);
                return tls.dial(host, port);
            }
        };
        Uploader.Source tokens = new Uploader.Source() {
            public String token() {
                return token;
            }
        };
        Loader loader = new Loader(counted, 1000, 60000);

        Feed feed = Feed.ofChannel(tokens, TEST_CHANNEL, null);
        long start = System.currentTimeMillis();
        loader.want(feed);
        while (feed.size() == 0 && feed.failure() == null) {
            pause(start);
        }
        require(feed.failure() == null, "contents: " + feed.failure());
        System.out.println("channel: " + feed.size() + " of " + feed.total() + " in "
                + (System.currentTimeMillis() - start) + " ms");
        feed.reached(feed.size() - 1);
        loader.kick(feed);
        start = System.currentTimeMillis();
        while (!feed.isComplete() && feed.failure() == null && feed.size() < 48) {
            feed.reached(feed.size() - 1);
            loader.kick(feed);
            pause(start);
        }
        require(feed.failure() == null && feed.size() > 0, "more: " + feed.failure());
        System.out.println("after paging: " + feed.size() + " of " + feed.total());

        // The pictures of the first few, as the grid would fetch them.
        final List<String> wanted = new ArrayList<String>();
        for (int i = 0; i < feed.size() && wanted.size() < 6; i++) {
            if (feed.get(i).picture.length() > 0) {
                wanted.add(feed.get(i).picture);
            }
        }
        final int count = wanted.size();
        require(count > 0, "no pictures in the test channel");
        final List<String> done = new ArrayList<String>();
        final Cache cache = new Cache(1024 * 1024, null);
        final PictureTask.Receiver receiver = new PictureTask.Receiver() {
            public void got(String url, byte[] file) {
                String what;
                try {
                    java.awt.image.BufferedImage image =
                            ImageIO.read(new ByteArrayInputStream(file));
                    what = file.length + " bytes, " + image.getWidth() + "x" + image.getHeight();
                } catch (Exception e) {
                    what = null;
                }
                synchronized (wanted) {
                    wanted.remove(url);
                    done.add(what);
                }
            }

            public void missed(String url, Throwable why) {
                synchronized (wanted) {
                    wanted.remove(url);
                    done.add(null);
                    System.out.println("  missed: " + why);
                }
            }
        };
        Loader.Source pictures = new Loader.Source() {
            public Loader.Task next() {
                synchronized (wanted) {
                    return wanted.isEmpty() ? null
                            : new PictureTask(wanted.get(0),
                                    PictureAddress.still(wanted.get(0), 71), cache, receiver);
                }
            }
        };
        start = System.currentTimeMillis();
        loader.want(pictures);
        while (size(done, wanted) < count) {
            pause(start);
        }
        for (String what : done) {
            require(what != null, "a picture did not arrive or does not decode");
            System.out.println("picture: " + what);
        }

        String[] scopes = {"mine", "network", "all"};
        for (int scope = ArenaApi.MINE; scope <= ArenaApi.ALL; scope++) {
            Feed search = Feed.search(tokens, scope == ArenaApi.MINE ? "W910i" : "paper",
                    scope, true);
            start = System.currentTimeMillis();
            loader.want(search);
            while (search.size() == 0 && !search.isComplete() && search.failure() == null) {
                pause(start);
            }
            require(search.failure() == null && search.size() > 0,
                    "block search " + scopes[scope] + ": " + search.failure());
            System.out.println("block search, " + scopes[scope] + ": " + search.size()
                    + " of " + search.total());
        }

        String[][] searches = {{"", "network"}, {"photo", "network"}, {"photo", "all"},
            {"are.na-j2me-test", "all"}};
        for (String[] wanted2 : searches) {
            int scope = wanted2[1].equals("all") ? ArenaApi.ALL : ArenaApi.NETWORK;
            ChannelResults channels = new ChannelResults(tokens, wanted2[0], scope, true);
            start = System.currentTimeMillis();
            loader.want(channels);
            while (channels.size() == 0 && !channels.isComplete() && channels.failure() == null) {
                pause(start);
            }
            require(channels.failure() == null, "channel search: " + channels.failure());
            System.out.println("channels to add to, " + wanted2[1] + " \"" + wanted2[0] + "\": "
                    + channels.size() + " so far");
        }

        long known = 0;
        for (int i = 0; i < feed.size() && known == 0; i++) {
            if (feed.get(i).kind == Entry.TEXT) {
                require(feed.get(i).connection != 0, "no connection id in the contents");
                known = feed.get(i).id;
            }
        }
        Connections connections = new Connections(tokens, known);
        start = System.currentTimeMillis();
        loader.want(connections);
        while (!connections.isComplete() && connections.failure() == null) {
            pause(start);
        }
        boolean listed = false;
        for (arena.api.Channel channel : connections.channels()) {
            listed |= channel.id == TEST_CHANNEL;
        }
        require(listed, "the block's connections do not name the test channel");
        System.out.println("connections of a block: " + connections.channels().length);

        ChannelDetails details = new ChannelDetails(tokens, TEST_CHANNEL, null);
        start = System.currentTimeMillis();
        loader.want(details);
        while (details.needsMore()) {
            pause(start);
        }
        require(details.failure() == null && details.info() != null
                && details.info().followers >= 0, "channel info: " + details.failure());
        System.out.println("channel info: \"" + details.info().title + "\", "
                + details.info().blocks + " blocks, " + details.info().followers + " followers");
        ChannelResults[] lists = {ChannelResults.ofBlock(tokens, known),
            ChannelResults.ofChannel(tokens, TEST_CHANNEL)};
        for (ChannelResults list : lists) {
            start = System.currentTimeMillis();
            loader.want(list);
            while (!list.isComplete() && list.size() == 0 && list.failure() == null) {
                pause(start);
            }
            require(list.failure() == null, "channels of: " + list.failure());
            System.out.println("channels listed: " + list.size() + " of " + list.total());
        }
        loader.stop();

        // Already there, so Are.na refuses, which counts as done.
        Entry block = null;
        for (int i = 0; i < feed.size() && block == null; i++) {
            if (feed.get(i).kind == Entry.TEXT) {
                block = feed.get(i);
            }
        }
        require(block != null, "no text block in the test channel");
        HttpClient http = new HttpClient(ArenaApi.HOST, counted, 1000);
        try {
            new ArenaApi(http, token).connect(block.id, TEST_CHANNEL);
        } finally {
            http.close();
        }
        System.out.println("connecting a block that is there already: accepted as done");
        System.out.println("browse smoke test passed, " + dials + " connections");
    }

    private static int size(List<String> done, Object lock) {
        synchronized (lock) {
            return done.size();
        }
    }

    private static void pause(long since) throws Exception {
        require(System.currentTimeMillis() - since < 90000, "timed out");
        Thread.sleep(20);
    }

    private static void require(boolean ok, String what) throws IOException {
        if (!ok) {
            throw new IOException(what);
        }
    }
}
