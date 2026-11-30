package arena.emutest;

import arena.api.ArenaApi;
import arena.app.App;
import arena.app.Flow;
import arena.app.HomeScreen;
import arena.app.Previews;
import arena.app.SetupScreen;
import arena.net.Dialer;
import arena.net.HttpClient;
import arena.net.HttpResponse;
import arena.net.HttpStatusException;
import arena.net.MidpSocketTransport;
import arena.net.ResponseHandler;
import arena.net.TlsDialer;
import arena.net.TransportFactory;
import arena.capture.Camera;
import arena.capture.MmapiCamera;
import arena.capture.MmapiSound;
import arena.capture.Recorder;
import arena.files.Gallery;
import arena.media.Exif;
import arena.media.Wav;
import arena.store.Entropy;
import arena.store.Item;
import arena.store.Records;
import arena.store.TokenFile;
import arena.tls.CertificateCache;
import arena.tls.PinnedVerifier;
import arena.tls.Transport;
import arena.ui.Ui;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Enumeration;
import java.util.Vector;
import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;
import javax.microedition.io.file.FileSystemRegistry;
import javax.microedition.lcdui.Display;
import javax.microedition.lcdui.Form;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;
import javax.microedition.midlet.MIDlet;

/**
 * Drives the app's screens by key codes in the emulator, with real RMS and file
 * access and a made-up server, then makes one real connection with a token that
 * is not valid. Prints its results and pictures of the screens to the console;
 * tools\emulator-test.ps1 reads them. It deletes the stores it uses, which are
 * this suite's own.
 */
public final class EmuTestMIDlet extends MIDlet implements Runnable {
    private static final int SOFT_LEFT = -6;
    private static final int SOFT_RIGHT = -7;
    private static final int UP = -1;
    private static final int DOWN = -2;
    private static final int LEFT = -3;
    private static final int RIGHT = -4;
    private static final int CLEAR = -8;
    private static final int CAMERA = -24;
    private static final int FIRE = -5;
    private static final int VOLUME_DOWN = -37;

    private static final String TOKEN = "made-up-token-for-the-emulator-0123456789";
    private static final String DEVICE = "emulator";

    private int failures;
    private int checks;
    private boolean started;
    private Ui ui;
    private App app;
    private Flow flow;
    private FakeEditor editor;
    private FakeCamera camera;
    private FakeSound sound;
    /* The folder the gallery looks in. */
    private String pictures;
    private boolean exited;

    protected void startApp() {
        if (!started) {
            started = true;
            new Thread(this).start();
        }
    }

    protected void pauseApp() {
    }

    protected void destroyApp(boolean unconditional) {
    }

    public void run() {
        try {
            offline();
            capture();
            voice();
            orientations();
            gallery();
        } catch (Throwable e) {
            check(false, "stopped: " + e);
            e.printStackTrace();
        }
        try {
            realCamera();
        } catch (Throwable e) {
            // Not a failure of the app: the emulator may have no camera.
            System.out.println("camera in the emulator: " + e);
        }
        try {
            realRecorder();
        } catch (Throwable e) {
            // Likewise for a microphone.
            System.out.println("recorder in the emulator: " + e);
        }
        try {
            online();
        } catch (Throwable e) {
            check(false, "real connection: " + e);
        }
        System.out.println("EMUTEST DONE checks=" + checks + " failures=" + failures);
        notifyDestroyed();
    }

    private void offline() throws Exception {
        String[] stores = {App.ACCOUNT_STORE, App.CHANNEL_STORE, App.CERTIFICATE_STORE,
            App.OUTBOX_STORE, App.PHOTO_STORE, App.RECENT_STORE, App.SETTINGS_STORE,
            App.NOTE_STORE, "entropy"};
        for (int i = 0; i < stores.length; i++) {
            Records.delete(stores[i]);
        }
        final String tokenUrl = writeTokenFile("  " + TOKEN + "\r\n");

        FakeAreNa server = new FakeAreNa();
        start(server);
        check(app.account() == null && !app.entropy.isReady(), "fresh start");
        shot("01-setup");

        try {
            app.importToken();
            check(false, "import before the keys");
        } catch (IOException e) {
            check(true, "import refused before enough keys: " + e.getMessage());
        }
        for (int i = 0; i < 12; i++) {
            press('1' + i % 9);
        }
        press(SOFT_LEFT);
        check(app.account() == null, "import key does nothing yet");
        shot("02-setup-keys");
        for (int i = 0; i < 30; i++) {
            press('1' + i % 9);
        }
        check(app.entropy.isReady(), "ready after the keys");
        check(Records.read("entropy") != null, "seed saved");
        shot("03-setup-ready");

        press(SOFT_LEFT);
        waitForTitle("Token imported");
        waitForRefresh();
        check(app.account() != null && TOKEN.equals(app.account().token), "token imported");
        check(app.account().userId == 42 && "Test Person".equals(app.account().userName), "user");
        check(app.channels() != null && app.channels().size() == 40, "40 channels: "
                + app.status());
        check(app.channels().get(20).title.equals("Gzipped channel"), "gzipped page");
        check(server.dials == 1 && server.requests == 3, "one connection, three requests");
        check(server.lastRequest.indexOf("Authorization: Bearer " + TOKEN) > 0, "token sent");
        shot("04-delete-question");
        press(SOFT_LEFT);
        check(ui.top() instanceof HomeScreen, "back home");
        for (int i = 0; i < 100 && exists(tokenUrl); i++) {
            Thread.sleep(50);
        }
        check(!exists(tokenUrl), "token file deleted");
        check(Records.read(App.ACCOUNT_STORE) != null && Records.read(App.CHANNEL_STORE) != null,
                "stored");
        check(!contains(Records.read(App.ACCOUNT_STORE), TOKEN.substring(0, 12)),
                "token not stored in the clear");
        shot("05-home");

        press(DOWN);
        check("Channels".equals(ui.top().title()), "channels screen");
        shot("07-channels");
        for (int i = 0; i < 3; i++) {
            press(VOLUME_DOWN);
        }
        press(DOWN);
        shot("08-channels-paged");
        press(FIRE);
        shot("09-channel");
        press(SOFT_RIGHT);
        press(SOFT_RIGHT);
        check(ui.top() instanceof HomeScreen, "back twice to home");
        press(SOFT_LEFT);
        shot("10-menu");
        press(UP);
        press(FIRE);
        check("About".equals(ui.top().title()), "about");
        shot("11-about");
        press(SOFT_RIGHT);
        check(ui.top() instanceof HomeScreen && !exited, "back home, still running");
        press(SOFT_RIGHT);
        check(exited, "right soft key on home exits");

        // A second run reads back what the first one stored.
        FakeAreNa silent = new FakeAreNa();
        silent.mode = FakeAreNa.SILENT;
        start(silent);
        check(app.entropy.isReady(), "random pool ready after restart");
        check(app.account() != null && TOKEN.equals(app.account().token)
                && app.account().userId == 42, "account after restart");
        check(app.channels() != null && app.channels().size() == 40
                && app.channels().get(1).title.equals("Channel number 2"), "channels after restart");
        check(ui.top() instanceof HomeScreen, "no set-up after restart");
        app.refreshIfStale();
        check(!app.isRefreshing() && silent.dials == 0, "a fresh list is left alone");

        app.refresh();
        for (int i = 0; i < 100 && silent.requests == 0; i++) {
            Thread.sleep(20);
        }
        check(app.isRefreshing(), "waiting for the server");
        shot("12-syncing");
        app.stopRefresh();
        check(!app.isRefreshing() && "Stopped".equals(app.status()), "stopped");
        Thread.sleep(300);
        check("Stopped".equals(app.status()) && app.channels().size() == 40, "nothing lost");

        silent.mode = FakeAreNa.REJECTING;
        app.refresh();
        waitForRefresh();
        check(app.status().startsWith("Token not accepted"), "rejected: " + app.status());
        check(app.channels().size() == 40, "list kept");
        shot("13-rejected");

        app.forget();
        check(app.account() == null && app.channels() == null
                && Records.read(App.ACCOUNT_STORE) == null
                && Records.read(App.CHANNEL_STORE) == null, "forgotten");
        press(DOWN);
        check(ui.top() instanceof SetupScreen, "set-up offered again");
        press(SOFT_LEFT);
        Thread.sleep(500);
        shot("14-no-file");
        check(app.account() == null, "nothing to import");
    }

    /* Notes and photos from the key press to the server. */
    private void capture() throws Exception {
        final String tokenUrl = writeTokenFile(TOKEN);
        FakeAreNa server = new FakeAreNa();
        start(server);
        app.importToken();
        app.refresh();
        waitForRefresh();
        TokenFile.delete(tokenUrl);
        ui.popToRoot();

        // A note: type it, search, mark two channels, send.
        press(UP);
        check(editor.isOpen() && "Note".equals(editor.title), "up writes a note");
        editor.type("A note\nfrom the emulator, with \"quotes\"");
        editor.done();
        check("Send to".equals(ui.top().title()), "picker: " + ui.top().title());
        shot("20-picker");
        // "Gzip" on the keypad.
        press('4');
        press('9');
        press('4');
        press('7');
        shot("21-picker-search");
        press(FIRE);
        check("1 selected".equals(ui.top().title()), "marked: " + ui.top().title());
        press(CLEAR);
        press('0');
        press(DOWN);
        press(FIRE);
        check("2 selected".equals(ui.top().title()), "two marked: " + ui.top().title());
        shot("22-picker-marked");
        press(SOFT_LEFT);
        check(ui.top() instanceof HomeScreen, "home at once");
        waitForSent(1);
        String first = (String) server.blocks.elementAt(0);
        check(first.startsWith("{\"value\":\"A note\\nfrom the emulator, with \\\"quotes\\\"\""),
                "note sent: " + first);
        check(app.recents().last.length == 2, "channels remembered");
        shot("23-home-sent");

        // The same channels again with one key.
        press(UP);
        check("".equals(editor.current()), "empty editor");
        editor.type("Second note");
        editor.done();
        check("2 selected".equals(ui.top().title()), "preselected: " + ui.top().title());
        shot("24-picker-recent");
        press(CLEAR);
        check("Send to".equals(ui.top().title()), "all unmarked: " + ui.top().title());
        press('#');
        waitForSent(2);
        String second = (String) server.blocks.elementAt(1);
        check(channelsOf(second).equals(channelsOf(first)), "same channels: " + second);

        // A photo, thrown away and taken again.
        press(FIRE);
        check("Camera".equals(ui.top().title()), "centre opens the camera");
        waitFor(camera, 1, 0);
        shot("25-camera");
        press(CAMERA);
        waitForTitle("Photo");
        waitFor(camera, 1, 1);
        check(app.outbox.count(Item.DRAFT) == 1, "saved when taken");
        Thread.sleep(500);
        shot("26-review");
        press(SOFT_RIGHT);
        waitFor(camera, 2, 1);
        check(app.outbox.all().length == 0 && "Camera".equals(ui.top().title()), "retake");
        press(SOFT_LEFT);
        waitForTitle("Photo");
        check(camera.width == 1600, "default size");
        press('#');
        check(ui.top() instanceof HomeScreen, "home after #");
        waitForSent(3);
        int length = Fixtures.PHOTO_JPEG_HEX.length() / 2;
        check(server.uploaded == length, "uploaded " + server.uploaded + " of " + length);
        check(((String) server.blocks.elementAt(2)).indexOf(
                "https://s3.amazonaws.com/arena_images-temp/uploads/u/p.jpg") > 0, "photo block");
        check(Records.read(App.PHOTO_STORE) == null, "photo cleared");

        // The camera key works from other screens, and leaving stops the camera.
        press(DOWN);
        press(CAMERA);
        waitFor(camera, 3, 2);
        press(SOFT_RIGHT);
        waitFor(camera, 3, 3);
        check("Channels".equals(ui.top().title()), "back from the camera");
        press(SOFT_RIGHT);
        camera.refuse = true;
        press(FIRE);
        Thread.sleep(300);
        shot("27-camera-refused");
        press(SOFT_RIGHT);
        camera.refuse = false;

        // A reply that never comes: the block is looked for, not sent twice.
        server.loseBlockReply = true;
        press(UP);
        editor.type("Doubtful note");
        editor.done();
        press('#');
        for (int i = 0; i < 200 && app.uploader.retryIn() == 0; i++) {
            Thread.sleep(50);
        }
        check(app.outbox.all().length == 1 && app.outbox.all()[0].maybeSent, "in doubt");
        shot("28-home-waiting");
        press(SOFT_LEFT);
        press(FIRE);
        check("Outbox".equals(ui.top().title()), "outbox");
        shot("29-outbox");
        press(FIRE);
        shot("30-item-doubt");
        press(SOFT_RIGHT);
        press(SOFT_LEFT);
        waitForSent(4);
        check(server.blocks.size() == 4, "not sent twice: " + server.blocks.size());
        press(SOFT_RIGHT);

        // Going back from the channels of a note returns to its text.
        press(UP);
        editor.type("Unsent");
        editor.done();
        press(SOFT_RIGHT);
        check(editor.isOpen() && "Unsent".equals(editor.current()), "text again");
        editor.type("Unsent, changed");
        editor.done();
        press('*');
        check("Title".equals(editor.title), "title editor");
        editor.type("My title");
        editor.done();
        editor.type("Some words");
        editor.done();
        press(SOFT_RIGHT);
        editor.back();
        check(ui.top() instanceof HomeScreen && app.outbox.count(Item.DRAFT) == 1, "a draft");
        Item draft = app.outbox.all()[0];
        check("Unsent, changed".equals(draft.text) && "My title".equals(draft.title)
                && "Some words".equals(draft.description), "draft kept whole");
        shot("31-home-draft");
        press(SOFT_LEFT);
        press(FIRE);
        press(FIRE);
        shot("32-item-draft");
        press(UP);
        press(FIRE);
        check("Delete".equals(ui.top().title()), "asks first");
        press(SOFT_LEFT);
        check(app.outbox.all().length == 0, "deleted");
        shot("33-outbox-empty");
        press(SOFT_RIGHT);
        check(ui.top() instanceof HomeScreen && !exited, "home again");

        // Half a note survives.
        press(UP);
        editor.type("Half a thou");
        flow.saveEdit();
        check("Half a thou".equals(app.noteDraft()), "saved while typing");
        editor.back();
        press(UP);
        check("Half a thou".equals(editor.current()), "offered again");
        editor.type("");
        editor.back();
        check("".equals(app.noteDraft()), "cleared");

        // Menu: the photo size.
        press(SOFT_LEFT);
        press(DOWN);
        press(DOWN);
        press(FIRE);
        check(app.photoWidth() == 640, "next size");
        shot("34-menu");
        press(SOFT_RIGHT);

        // Queued items and settings outlive the app.
        server.mode = FakeAreNa.SILENT;
        press(UP);
        editor.type("Kept over a restart");
        editor.done();
        press('#');
        Thread.sleep(300);
        app.shutdown();
        ui.close();
        FakeAreNa again = new FakeAreNa();
        start(again);
        check(app.outbox.count(Item.QUEUED) == 1 && app.photoWidth() == 640
                && app.recents().last.length == 2, "after restart");
        app.startWork();
        waitForSent(1);
        check(((String) again.blocks.elementAt(0)).indexOf("Kept over a restart") > 0,
                "sent after restart");

        // A new channel from the picker, marked on the way back.
        press(UP);
        editor.type("For a new channel");
        editor.done();
        press(CLEAR);
        press(UP);
        shot("35-picker-new-row");
        press(FIRE);
        check("Channel name".equals(editor.title), "asks for a name: " + editor.title);
        editor.type("  Made on the phone ");
        editor.done();
        check("Made on the phone".equals(ui.top().title()), "asks who may see it");
        shot("36-visibility");
        again.mode = FakeAreNa.REJECTING;
        press(FIRE);
        Thread.sleep(500);
        check("New channel".equals(ui.top().title()) && again.channels.size() == 0, "refused");
        shot("37-create-refused");
        again.mode = FakeAreNa.NORMAL;
        press(SOFT_LEFT);
        waitForTitle("1 selected");
        check(again.channels.size() == 1 && ((String) again.channels.elementAt(0))
                .indexOf("\"visibility\":\"private\"") > 0, "private channel asked for");
        check(app.channels().size() == 41 && app.channels().get(0).id == 999, "in the list");
        shot("38-picker-created");
        press(SOFT_LEFT);
        waitForSent(2);
        String last = (String) again.blocks.elementAt(1);
        check("\"channels\":[{\"id\":999}]}".equals(channelsOf(last)), "sent there: " + last);
        app.shutdown();
        ui.close();
    }

    /* Recordings from the held key to the server. */
    private void voice() throws Exception {
        FakeAreNa server = new FakeAreNa();
        start(server);
        ui.popToRoot();

        press(RIGHT);
        check("Voice".equals(ui.top().title()), "right opens voice");
        shot("40-voice");

        // A press is not a recording.
        press(FIRE);
        Thread.sleep(200);
        release(FIRE);
        waitForClosed(1);
        check(app.outbox.all().length == 0 && "Voice".equals(ui.top().title()), "too short");
        shot("41-voice-short");

        // Nor is a key let go before the recorder has started.
        sound.delay = 600;
        press(FIRE);
        Thread.sleep(100);
        release(FIRE);
        waitForClosed(2);
        sound.delay = 0;
        check(app.outbox.all().length == 0 && sound.stopped == 0, "let go too early");

        // The right soft key throws a recording away.
        press(FIRE);
        Thread.sleep(900);
        shot("42-recording");
        press(CAMERA);
        check("Voice".equals(ui.top().title()), "no camera while recording");
        press(SOFT_RIGHT);
        waitForClosed(3);
        check(app.outbox.all().length == 0 && "Voice".equals(ui.top().title()), "cancelled");

        sound.refuse = true;
        press(FIRE);
        waitForClosed(4);
        sound.refuse = false;
        check(app.outbox.all().length == 0, "refused");
        shot("43-voice-refused");

        // A question over the screen while starting: then only a press stops.
        sound.delay = 1500;
        press(FIRE);
        Thread.sleep(200);
        Display.getDisplay(this).setCurrent(new Form("A question"));
        Thread.sleep(500);
        Display.getDisplay(this).setCurrent(ui);
        Thread.sleep(1200);
        sound.delay = 0;
        release(FIRE);
        Thread.sleep(900);
        check(sound.stopped == 0, "a release after a question changes nothing");
        shot("46-recording-latched");
        press(FIRE);
        waitForClosed(5);
        Thread.sleep(300);
        check(app.outbox.count(Item.DRAFT) == 1, "stopped by a press after a question");
        press(SOFT_RIGHT);
        check(app.outbox.all().length == 0, "re-record drops it");

        // Held and let go.
        press(FIRE);
        Thread.sleep(1200);
        release(FIRE);
        waitForClosed(6);
        Thread.sleep(500);
        check(app.outbox.count(Item.DRAFT) == 1, "saved when let go");
        Item first = app.outbox.all()[0];
        byte[] kept = app.outbox.media(first);
        check(first.kind == Item.VOICE && kept.length == 58 + FakeSound.SAMPLES
                && Wav.parse(kept).millis() == 1000, "halved: " + kept.length);
        shot("44-voice-review");

        // Hearing it, and the end of it.
        press(FIRE);
        for (int i = 0; i < 100 && sound.ended == null; i++) {
            Thread.sleep(20);
        }
        Thread.sleep(100);
        check(sound.played == 44 + 2 * FakeSound.SAMPLES, "played as PCM: " + sound.played);
        shot("45-voice-playing");
        sound.ended.run();
        check(sound.silenced == 1, "player closed at the end");
        press(FIRE);
        Thread.sleep(300);
        press(FIRE);
        Thread.sleep(100);
        check(sound.silenced == 2, "stopped by the centre key");

        // Again, ended by a second press, as after a release that got lost.
        press(SOFT_RIGHT);
        check("Voice".equals(ui.top().title()) && app.outbox.all().length == 0, "re-record");
        press(FIRE);
        Thread.sleep(900);
        press(FIRE);
        waitForClosed(7);
        Thread.sleep(300);
        check(app.outbox.count(Item.DRAFT) == 1, "stopped by a press");
        press('#');
        check(ui.top() instanceof HomeScreen, "home after #");
        waitForSent(1);
        check(server.uploaded == 58 + FakeSound.SAMPLES, "uploaded " + server.uploaded);
        check(server.lastPut.indexOf("Content-Type: audio/wav") > 0, "sent as WAV");
        check(Records.read(App.PHOTO_STORE) == null, "recording cleared");

        // Full quality, chosen in the menu: all 16 bits, also after a restart.
        press(SOFT_LEFT);
        press(DOWN);
        press(DOWN);
        press(DOWN);
        press(FIRE);
        check(app.isFullVoice() && app.photoWidth() == 640, "full quality chosen");
        shot("47-menu-voice");
        app.shutdown();
        ui.close();
        server = new FakeAreNa();
        start(server);
        ui.popToRoot();
        check(app.isFullVoice() && app.photoWidth() == 640, "kept over a restart");
        press(RIGHT);
        press(FIRE);
        Thread.sleep(1200);
        release(FIRE);
        waitForClosed(1);
        Thread.sleep(500);
        check(app.outbox.count(Item.DRAFT) == 1
                && app.outbox.all()[0].size == FakeSound.wav().length, "all 16 bits kept");
        press(FIRE);
        for (int i = 0; i < 100 && sound.ended == null; i++) {
            Thread.sleep(20);
        }
        check(sound.played == FakeSound.wav().length, "played as recorded");
        press('#');
        waitForSent(1);
        check(server.uploaded == FakeSound.wav().length, "sent whole: " + server.uploaded);
        press(SOFT_LEFT);
        press(DOWN);
        press(DOWN);
        press(DOWN);
        press(FIRE);
        press(SOFT_RIGHT);
        check(!app.isFullVoice(), "normal again");

        // Leaving in the middle keeps nothing; covered by something else, it is kept.
        press(RIGHT);
        press(FIRE);
        Thread.sleep(900);
        ui.popToRoot();
        waitForClosed(2);
        check(app.outbox.all().length == 0, "left");
        app.shutdown();
        ui.close();
    }

    /* The phone's own turning of images against what each orientation means. */
    private void orientations() {
        int[] colors = {0x000000, 0xff0000, 0x00ff00, 0x0000ff, 0xffff00, 0xffffff};
        Image stored = Image.createImage(3, 2);
        Graphics g = stored.getGraphics();
        for (int i = 0; i < 6; i++) {
            g.setColor(colors[i]);
            g.fillRect(i % 3, i / 3, 1, 1);
        }
        // Where the six pixels belong, row by row, for orientations 1 to 8.
        String[] shown = {"012345", "210543", "543210", "345012",
            "031425", "304152", "524130", "251403"};
        for (int o = 1; o <= 8; o++) {
            Image image = Previews.orient(stored, o);
            int width = o < 5 ? 3 : 2;
            boolean right = image.getWidth() == width && image.getHeight() == 6 / width;
            if (right) {
                int[] pixels = new int[6];
                image.getRGB(pixels, 0, width, 0, 0, width, 6 / width);
                for (int i = 0; i < 6; i++) {
                    int expected = colors[shown[o - 1].charAt(i) - '0'];
                    // Screens keep fewer than 8 bits of each colour.
                    right &= (pixels[i] & 0xe0e0e0) == (expected & 0xe0e0e0);
                }
            }
            check(right, "orientation " + o);
        }
    }

    /* Picture files from the grid to the server. */
    private void gallery() throws Exception {
        byte[] photo = FakeAreNa.unhex(Fixtures.PHOTO_JPEG_HEX);
        emptyPictureFolder();
        // A file that is not a picture, and one that only claims to be.
        writeFile(pictures + "notes.txt", new byte[] {1});
        writeFile(pictures + "broken.jpg", new byte[] {1, 2, 3});
        // File times may be kept to the second only.
        Thread.sleep(1100);
        writeFile(pictures + "plain.jpg", photo);
        Thread.sleep(1100);
        folder(pictures + "100TEST/");
        byte[] camera = withThumbnail(photo);
        writeFile(pictures + "100TEST/DSC00001.JPG", camera);

        FakeAreNa server = new FakeAreNa();
        start(server);
        ui.popToRoot();
        press(LEFT);
        check("Gallery".equals(ui.top().title()), "left opens the gallery");
        Thread.sleep(1500);
        shot("50-grid-loading");
        Thread.sleep(1500);
        shot("51-grid");

        // A closer look at the first, the newest.
        press('*');
        check("DSC00001.JPG".equals(ui.top().title()), "newest first: " + ui.top().title());
        Thread.sleep(700);
        shot("52-picture");
        press(FIRE);
        press(RIGHT);
        Thread.sleep(200);
        shot("52-picture-turned");
        press(SOFT_RIGHT);
        check("1 selected".equals(ui.top().title()), "marked there: " + ui.top().title());
        Thread.sleep(1000);
        shot("52-grid-turned");
        press(SOFT_LEFT);
        check(app.outbox.all().length == 1 && app.outbox.all()[0].turn == 1, "turned draft");
        press(SOFT_RIGHT);
        press('*');
        Thread.sleep(500);
        press(LEFT);
        press(SOFT_RIGHT);
        press(CLEAR);
        check("Gallery".equals(ui.top().title()), "unmarked");

        // With nothing marked, the one under the cursor goes. Back drops it.
        press(RIGHT);
        press(SOFT_LEFT);
        check(app.outbox.all().length == 1 && app.outbox.all()[0].file.endsWith("/plain.jpg")
                && app.outbox.all()[0].size == photo.length, "the one under the cursor");
        press(SOFT_RIGHT);
        check("Gallery".equals(ui.top().title()) && app.outbox.all().length == 0, "dropped");

        // Two marked ones, to one choice of channels.
        press(FIRE);
        press(LEFT);
        press(FIRE);
        check("2 selected".equals(ui.top().title()), "two marked: " + ui.top().title());
        shot("53-grid-marked");
        press(SOFT_LEFT);
        check(app.outbox.count(Item.DRAFT) == 2, "two drafts");
        shot("54-picker-pictures");
        press('*');
        check(!editor.isOpen(), "no title for two");
        press(SOFT_RIGHT);
        check("2 selected".equals(ui.top().title()) && app.outbox.all().length == 0,
                "marks kept, drafts dropped");
        press(SOFT_LEFT);
        if (ui.top().title().equals("Send to")) {
            press(FIRE);
        }
        press(SOFT_LEFT);
        check(ui.top() instanceof HomeScreen, "home at once");
        waitForSent(2);
        // The older goes first.
        check(server.uploaded == camera.length, "newest last: " + server.uploaded);
        check(server.lastPut.indexOf("Content-Type: image/jpeg") > 0, "as JPEG");
        check(exists(pictures + "plain.jpg"), "file kept");
        check(app.justSent() && app.sendBadge() == null, "sent, said on the home screen only");
        shot("55-home-just-sent");
        Thread.sleep(App.SENT_SHOWN + 200);
        check(!app.justSent() && app.sendStatus().length() == 0, "no longer said");
        shot("56-home-later");

        // The same channels with one key.
        press(LEFT);
        Thread.sleep(1000);
        press('#');
        check(ui.top() instanceof HomeScreen, "home after #");
        waitForSent(3);

        // Turned, it arrives saying so.
        press(LEFT);
        Thread.sleep(1000);
        press('*');
        Thread.sleep(500);
        press(LEFT);
        press(SOFT_RIGHT);
        press('#');
        waitForSent(4);
        byte[] arrived = server.lastPut.substring(server.lastPut.indexOf("\r\n\r\n") + 4)
                .getBytes();
        int orientation = Exif.read(new ByteArrayInputStream(arrived)).orientation;
        check(orientation == 8 && arrived.length == server.uploaded
                && server.uploaded > camera.length, "turned upload: " + orientation);

        // Many pictures: paging, and no more than twenty at once.
        for (int i = 0; i < 22; i++) {
            writeFile(pictures + "many" + (10 + i) + ".jpg", photo);
        }
        press(LEFT);
        Thread.sleep(3000);
        for (int i = 0; i < 22; i++) {
            press(FIRE);
            press(RIGHT);
        }
        check("20 selected".equals(ui.top().title()), "at most: " + ui.top().title());
        shot("57-grid-most");
        press(VOLUME_DOWN);
        press(VOLUME_DOWN);
        press(UP);
        press(DOWN);
        Thread.sleep(3000);
        shot("58-grid-end");
        press(SOFT_RIGHT);
        check(ui.top() instanceof HomeScreen && app.outbox.all().length == 0, "left");

        // A file that goes before it is sent: the item says so.
        server.mode = FakeAreNa.SILENT;
        press(LEFT);
        Thread.sleep(1500);
        press(SOFT_LEFT);
        TokenFile.delete(app.outbox.all()[0].file);
        press('#');
        for (int i = 0; i < 200 && app.outbox.count(Item.FAILED) == 0; i++) {
            Thread.sleep(50);
        }
        check(app.outbox.count(Item.FAILED) == 1, "missing file fails");
        press(SOFT_LEFT);
        press(FIRE);
        shot("59-outbox-file");
        press(FIRE);
        shot("60-item-file");
        app.delete(app.outbox.all()[0]);
        app.shutdown();
        ui.close();
        emptyPictureFolder();
    }

    private void emptyPictureFolder() throws IOException {
        folder(pictures);
        deleteIn(pictures + "100TEST/");
        deleteIn(pictures);
    }

    private static void deleteIn(String url) throws IOException {
        if (!exists(url)) {
            return;
        }
        Vector names = new Vector();
        FileConnection dir = (FileConnection) Connector.open(url, Connector.READ);
        try {
            for (Enumeration e = dir.list(); e.hasMoreElements();) {
                names.addElement(e.nextElement());
            }
        } finally {
            dir.close();
        }
        for (int i = 0; i < names.size(); i++) {
            String name = (String) names.elementAt(i);
            // An empty folder goes like a file.
            TokenFile.delete(url + name);
        }
    }

    /* The picture with itself as the small picture a camera puts inside. */
    private static byte[] withThumbnail(byte[] picture) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeShort(0xffd8);
        out.writeShort(0xffe1);
        // The TIFF structure: an empty first directory, then the thumbnail's.
        int start = 8 + 6 + 30;
        out.writeShort(2 + 6 + start + picture.length);
        out.write("Exif".getBytes());
        out.writeShort(0);
        out.writeShort(0x4d4d);
        out.writeShort(42);
        out.writeInt(8);
        out.writeShort(0);
        out.writeInt(14);
        out.writeShort(2);
        out.writeShort(0x0201);
        out.writeShort(4);
        out.writeInt(1);
        out.writeInt(start);
        out.writeShort(0x0202);
        out.writeShort(4);
        out.writeInt(1);
        out.writeInt(picture.length);
        out.writeInt(0);
        out.write(picture);
        // The rest of the file, without its own start marker.
        out.write(picture, 2, picture.length - 2);
        return bytes.toByteArray();
    }

    private static void folder(String url) throws IOException {
        FileConnection dir = (FileConnection) Connector.open(url, Connector.READ_WRITE);
        try {
            if (!dir.exists()) {
                dir.mkdir();
            }
        } finally {
            dir.close();
        }
    }

    private static void writeFile(String url, byte[] contents) throws IOException {
        FileConnection file = (FileConnection) Connector.open(url, Connector.READ_WRITE);
        try {
            if (!file.exists()) {
                file.create();
            }
            OutputStream out = file.openOutputStream();
            out.write(contents);
            out.close();
        } finally {
            file.close();
        }
    }

    private void waitForClosed(int count) throws InterruptedException {
        for (int i = 0; i < 100 && sound.closed != count; i++) {
            Thread.sleep(50);
        }
        // Time for the screen to learn of it.
        Thread.sleep(100);
        check(sound.closed == count, "recorder closed " + sound.closed);
    }

    /* Whether the phone's recording code runs here; the sound is not judged. */
    private void realRecorder() throws Exception {
        Recorder real = new MmapiSound().newRecorder();
        try {
            real.start();
            Thread.sleep(1000);
            byte[] bytes = real.stop();
            Wav wav = Wav.parse(bytes);
            System.out.println("recorder in the emulator: " + bytes.length + " bytes"
                    + (wav == null ? ", not WAV"
                            : ", " + wav.rate + " Hz, " + wav.millis() + " ms"));
        } finally {
            real.close();
        }
    }

    /* Whether the phone's camera code runs here; the pictures are not judged. */
    private void realCamera() throws Exception {
        Camera real = new MmapiCamera();
        try {
            real.open(ui, 0, ui.contentTop(), ui.getWidth(), ui.contentHeight());
            byte[] jpeg = real.snapshot(640, 480);
            Image image = Image.createImage(jpeg, 0, jpeg.length);
            System.out.println("camera in the emulator: " + jpeg.length + " bytes, "
                    + image.getWidth() + "x" + image.getHeight());
        } finally {
            real.close();
        }
    }

    private void waitForSent(int count) throws InterruptedException {
        for (int i = 0; i < 200 && (app.uploader.sentCount() < count
                || app.outbox.count(Item.QUEUED) > 0); i++) {
            Thread.sleep(50);
        }
        check(app.uploader.sentCount() == count && app.outbox.count(Item.QUEUED) == 0,
                "sent " + count + ": " + app.sendStatus());
    }

    private void waitFor(FakeCamera c, int opened, int closed) throws InterruptedException {
        for (int i = 0; i < 100 && (c.opened != opened || c.closed != closed); i++) {
            Thread.sleep(50);
        }
        // Time for the screen to learn of it.
        Thread.sleep(100);
        check(c.opened == opened && c.closed == closed,
                "camera opened " + c.opened + ", closed " + c.closed);
    }

    private static String channelsOf(String block) {
        return block.substring(block.indexOf("\"channels\":"));
    }

    /* The phone's own socket, our TLS, and the real server. */
    private void online() throws Exception {
        Entropy entropy = app.entropy;
        CertificateCache certificates = new CertificateCache();
        Dialer dialer = new TlsDialer(new TransportFactory() {
            public Transport newTransport() {
                return new MidpSocketTransport();
            }
        }, entropy, new PinnedVerifier(certificates), 30000);
        HttpClient http = new HttpClient(ArenaApi.HOST, dialer, 1000);
        try {
            final StringBuffer pong = new StringBuffer();
            for (int i = 0; i < 2; i++) {
                long start = System.currentTimeMillis();
                pong.setLength(0);
                http.get("/v3/ping", "Accept-Encoding: gzip\r\n", new ResponseHandler() {
                    public void handle(HttpResponse response) throws IOException {
                        InputStream in = response.body();
                        for (int c = in.read(); c >= 0; c = in.read()) {
                            pong.append((char) c);
                        }
                    }
                });
                System.out.println("ping " + (System.currentTimeMillis() - start) + " ms: " + pong);
            }
            check(pong.length() > 0, "real reply");
            check(certificates.isChanged(), "certificate remembered");
            try {
                new ArenaApi(http, TOKEN).me();
                check(false, "made-up token accepted");
            } catch (HttpStatusException e) {
                check(e.status == 401, "made-up token refused with " + e.status);
            }
        } finally {
            http.close();
        }
    }

    private void start(Dialer dialer) {
        if (pictures == null) {
            pictures = "file:///" + FileSystemRegistry.listRoots().nextElement()
                    + "arena-pictures/";
        }
        exited = false;
        app = new App(new Entropy(), new CertificateCache(), dialer, DEVICE);
        ui = new Ui(app);
        editor = new FakeEditor();
        camera = new FakeCamera();
        sound = new FakeSound();
        flow = new Flow(app, ui, editor, camera, sound, new Gallery(new String[] {pictures}));
        final Ui canvas = ui;
        app.setListener(new Runnable() {
            public void run() {
                canvas.repaint();
            }
        });
        app.load();
        ui.push(new HomeScreen(flow, new Runnable() {
            public void run() {
                app.shutdown();
                exited = true;
            }
        }));
        if (app.account() == null) {
            ui.push(new SetupScreen(app));
        }
        Display.getDisplay(this).setCurrent(ui);
    }

    private void press(int code) throws InterruptedException {
        // Key presses in the same millisecond count once.
        Thread.sleep(3);
        ui.handleKey(code);
    }

    private void release(int code) throws InterruptedException {
        ui.handleRelease(code);
    }

    private void waitForTitle(String title) throws InterruptedException {
        for (int i = 0; i < 200 && !title.equals(ui.top().title()); i++) {
            Thread.sleep(50);
        }
        check(title.equals(ui.top().title()), "screen " + title + ", got " + ui.top().title());
    }

    private void waitForRefresh() throws InterruptedException {
        Thread.sleep(50);
        for (int i = 0; i < 200 && app.isRefreshing(); i++) {
            Thread.sleep(50);
        }
        check(!app.isRefreshing(), "refresh finished");
    }

    private static String writeTokenFile(String text) throws IOException {
        // Remove any left over from an earlier run.
        TokenFile old = TokenFile.find();
        while (old != null) {
            TokenFile.delete(old.url);
            old = TokenFile.find();
        }
        Enumeration roots = FileSystemRegistry.listRoots();
        String root = (String) roots.nextElement();
        String folder = "file:///" + root + "other/";
        FileConnection dir = (FileConnection) Connector.open(folder, Connector.READ_WRITE);
        try {
            if (!dir.exists()) {
                dir.mkdir();
            }
        } finally {
            dir.close();
        }
        String url = folder + TokenFile.NAME;
        FileConnection file = (FileConnection) Connector.open(url, Connector.READ_WRITE);
        try {
            file.create();
            OutputStream out = file.openOutputStream();
            out.write(text.getBytes());
            out.close();
        } finally {
            file.close();
        }
        System.out.println("token file " + url);
        return url;
    }

    private static boolean exists(String url) throws IOException {
        FileConnection file = (FileConnection) Connector.open(url, Connector.READ);
        try {
            return file.exists();
        } finally {
            file.close();
        }
    }

    private static boolean contains(byte[] data, String text) {
        return new String(data).indexOf(text) >= 0;
    }

    private void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failures++;
        }
        System.out.println((ok ? "pass " : "FAIL ") + what);
    }

    /* The screen as it would be drawn, as runs of one colour per row. */
    private void shot(String name) {
        int width = 240;
        int height = 320;
        Image image = Image.createImage(width, height);
        Graphics g = image.getGraphics();
        ui.render(g, width, height);
        System.out.println("SHOT " + name + " " + width + " " + height);
        int[] row = new int[width];
        for (int y = 0; y < height; y++) {
            image.getRGB(row, 0, width, 0, y, width, 1);
            StringBuffer line = new StringBuffer("ROW");
            int x = 0;
            while (x < width) {
                int n = 1;
                while (x + n < width && row[x + n] == row[x]) {
                    n++;
                }
                line.append(' ').append(n).append(':')
                        .append(Integer.toHexString(row[x] & 0xffffff));
                x += n;
            }
            System.out.println(line.toString());
        }
    }
}
