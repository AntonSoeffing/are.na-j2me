package arena.desktop;

import arena.api.ArenaApi;
import arena.media.Wav;
import arena.net.ByteBody;
import arena.net.Dialer;
import arena.net.HttpClient;
import arena.net.Link;
import arena.net.RequestBody;
import arena.net.TlsDialer;
import arena.net.TransportFactory;
import arena.store.Account;
import arena.store.Item;
import arena.store.Outbox;
import arena.sync.Files;
import arena.sync.Uploader;
import arena.tls.PinnedVerifier;
import arena.tls.RandomSource;
import arena.tls.Transport;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Paths;
import java.security.SecureRandom;
import javax.imageio.ImageIO;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

/**
 * Sends a note, a photo, a recording and a picture file with the phone's code
 * and the account in the token file, then takes the note out of the channel and
 * connects it again. It writes to one channel only, the private
 * are.na-j2me-test, and leaves the four blocks there. Prints no token.
 *
 * usage: UploadSmoke <token file>
 */
public final class UploadSmoke {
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

        byte[] wav = Wav.compress(tone());
        Item voice = outbox.addVoice("smoke-voice-" + run, System.currentTimeMillis(), wav);
        outbox.queue(voice, channels);
        voice.description = "Upload test from the J2ME code";
        send(uploader, voice, "recording of " + wav.length + " bytes");

        final byte[] picture = picture();
        uploader.setFiles(new Files() {
            public RequestBody body(String url) {
                return new ByteBody(picture);
            }
        });
        Item file = outbox.addFile("smoke-file-" + run, System.currentTimeMillis(),
                "file:///c:/pictures/DSC-smoke.jpg", picture.length, 0);
        outbox.queue(file, channels);
        file.description = "Upload test from the J2ME code";
        send(uploader, file, "picture file of " + picture.length + " bytes");

        // As after a lost reply: the uploader must find the note and not post it again.
        Item again = outbox.add(note.mark, System.currentTimeMillis(), note.text, null);
        outbox.queue(again, channels);
        again.maybeSent = true;
        send(uploader, again, "lost reply check");

        HttpClient http = new HttpClient(ArenaApi.HOST, counted, 1000);
        try {
            ArenaApi api = new ArenaApi(http, token);
            if (!api.hasBlock(TEST_CHANNEL, note.mark) || !api.hasBlock(TEST_CHANNEL, photo.mark)
                    || !api.hasBlock(TEST_CHANNEL, voice.mark)
                    || !api.hasBlock(TEST_CHANNEL, file.mark)
                    || api.hasBlock(TEST_CHANNEL, "smoke-absent-" + run)) {
                throw new IOException("the marks do not tell the blocks apart");
            }
        } finally {
            http.close();
            uploader.stop();
        }
        connecting(outbox, counted, token, note.mark);
        System.out.println("upload smoke test passed, " + dials + " connections");
    }

    /* The note out of the test channel and back in, by way of the outbox. */
    private static void connecting(Outbox outbox, Dialer dialer, final String token,
            String mark) throws IOException {
        Uploader uploader = new Uploader(outbox, dialer, new Uploader.Source() {
            public String token() {
                return token;
            }
        }, 1000);
        HttpClient http = new HttpClient(ArenaApi.HOST, dialer, 1000);
        try {
            ArenaApi api = new ArenaApi(http, token);
            long block = 0;
            long connection = 0;
            arena.api.EntryPage page = api.contents(TEST_CHANNEL, 1);
            for (Object o : page.entries) {
                arena.api.Entry entry = (arena.api.Entry) o;
                // The newest text block is the note just sent.
                if (block == 0 && entry.kind == arena.api.Entry.TEXT) {
                    block = entry.id;
                    connection = entry.connection;
                }
            }
            if (block == 0 || connection == 0 || api.findConnection(TEST_CHANNEL, block)
                    != connection) {
                throw new IOException("the note or its connection was not found");
            }
            Item out = outbox.addConnection(mark, System.currentTimeMillis(), block, "smoke",
                    new long[] {TEST_CHANNEL}, new long[] {connection});
            outbox.queue(out, new long[0]);
            send(uploader, out, "disconnecting");
            if (api.findConnection(TEST_CHANNEL, block) != 0
                    || api.connections(block, 1).channels.size() != 0) {
                throw new IOException("still connected");
            }
            Item in = outbox.addConnection(mark, System.currentTimeMillis(), block, "smoke",
                    new long[0], new long[0]);
            outbox.queue(in, new long[] {TEST_CHANNEL});
            send(uploader, in, "connecting a block that was in no channel");
            long again = api.findConnection(TEST_CHANNEL, block);
            if (again == 0 || api.connections(block, 1).channels.size() != 1) {
                throw new IOException("not connected again");
            }
            // With the old id, which is gone: it must be looked for.
            Item stale = outbox.addConnection(mark, System.currentTimeMillis(), block, "smoke",
                    new long[] {TEST_CHANNEL}, new long[] {connection});
            outbox.queue(stale, new long[0]);
            send(uploader, stale, "disconnecting with a stale id");
            api.connect(block, TEST_CHANNEL);
        } finally {
            http.close();
            uploader.stop();
        }
    }

    private static void send(Uploader uploader, Item item, String what) throws IOException {
        long start = System.currentTimeMillis();
        uploader.sendNext();
        if (!item.removed) {
            throw new IOException(what + " was not sent: " + item.problem);
        }
        System.out.println(what + ": done in " + (System.currentTimeMillis() - start) + " ms");
    }

    /* Two seconds of a 440 Hz tone, as the phone would record it. */
    private static byte[] tone() throws IOException {
        byte[] samples = new byte[2 * 16000];
        for (int i = 0; i < 16000; i++) {
            int value = (int) (8000 * Math.sin(2 * Math.PI * 440 * i / 8000));
            samples[2 * i] = (byte) value;
            samples[2 * i + 1] = (byte) (value >> 8);
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        AudioSystem.write(new AudioInputStream(new ByteArrayInputStream(samples),
                new AudioFormat(8000, 16, 1, true, false), 16000),
                AudioFileFormat.Type.WAVE, bytes);
        return bytes.toByteArray();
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
