package arena.desktop;

import arena.api.ArenaApi;
import arena.net.Dialer;
import arena.net.HttpClient;
import arena.net.Link;
import arena.net.TlsDialer;
import arena.net.TransportFactory;
import arena.store.Account;
import arena.store.Item;
import arena.store.Outbox;
import arena.sync.Uploader;
import arena.tls.PinnedVerifier;
import arena.tls.RandomSource;
import arena.tls.Transport;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.SecureRandom;
import javax.imageio.ImageIO;

/**
 * Sends a note and a photo with the phone's code and the account in the token
 * file. It writes to one channel only, the private are.na-j2me-test, and leaves
 * the two blocks there. Prints no token.
 *
 * usage: UploadSmoke <token file>
 */
public final class UploadSmoke {
    private static final long TEST_CHANNEL = 6075269;

    private static int dials;

    public static void main(String[] args) throws Exception {
        final String token = Account.parseToken(Files.readAllBytes(Paths.get(args[0])));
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

        Outbox outbox = new Outbox(new MemoryStore(), new MemoryStore());
        Uploader uploader = new Uploader(outbox, counted, new Uploader.Source() {
            public String token() {
                return token;
            }
        }, 1000);
        long[] channels = {TEST_CHANNEL};
        String run = Long.toHexString(secure.nextLong());

        Item note = outbox.add("smoke-note-" + run, System.currentTimeMillis(),
                "Upload test from the J2ME code: \"quotes\", äöüß and a\n"
                        + "second line.", null);
        outbox.queue(note, channels);
        send(uploader, note, "note");

        byte[] jpeg = picture();
        Item photo = outbox.add("smoke-photo-" + run, System.currentTimeMillis(), "", jpeg);
        outbox.queue(photo, channels);
        photo.description = "Upload test from the J2ME code";
        send(uploader, photo, "photo of " + jpeg.length + " bytes");

        // As after a lost reply: the uploader must find the note and not post it again.
        Item again = outbox.add(note.mark, System.currentTimeMillis(), note.text, null);
        outbox.queue(again, channels);
        again.maybeSent = true;
        send(uploader, again, "lost reply check");

        HttpClient http = new HttpClient(ArenaApi.HOST, counted, 1000);
        try {
            ArenaApi api = new ArenaApi(http, token);
            if (!api.hasBlock(TEST_CHANNEL, note.mark) || !api.hasBlock(TEST_CHANNEL, photo.mark)
                    || api.hasBlock(TEST_CHANNEL, "smoke-absent-" + run)) {
                throw new IOException("the marks do not tell the blocks apart");
            }
        } finally {
            http.close();
            uploader.stop();
        }
        System.out.println("upload smoke test passed, " + dials + " connections");
    }

    private static void send(Uploader uploader, Item item, String what) throws IOException {
        long start = System.currentTimeMillis();
        uploader.sendNext();
        if (!item.removed) {
            throw new IOException(what + " was not sent: " + item.problem);
        }
        System.out.println(what + ": done in " + (System.currentTimeMillis() - start) + " ms");
    }

    /* A 640x480 JPEG of about the size a phone photo of that format has. */
    private static byte[] picture() throws IOException {
        BufferedImage image = new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        for (int x = 0; x < 640; x += 8) {
            for (int y = 0; y < 480; y += 8) {
                g.setColor(Color.getHSBColor((x + y) / 1100f, 0.2f + x % 64 / 90f, 0.9f));
                g.fillRect(x, y, 8, 8);
            }
        }
        g.setColor(Color.BLACK);
        g.drawString("are.na-j2me upload test", 20, 30);
        g.dispose();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "jpeg", bytes);
        return bytes.toByteArray();
    }
}
