package arena.emutest;

import arena.api.ArenaApi;
import arena.app.App;
import arena.app.Flow;
import arena.app.HomeScreen;
import arena.app.Previews;
import arena.app.SetupScreen;
import javax.microedition.rms.RecordStore;
import javax.microedition.rms.RecordStoreException;
import arena.net.Dialer;
import arena.net.HttpClient;
import arena.net.HttpResponse;
import arena.net.HttpStatusException;
import arena.net.Link;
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
import arena.store.RmsBlobStore;
import arena.store.TokenFile;
import arena.sync.Updates;
import arena.tls.CertificateCache;
import arena.tls.PinnedVerifier;
import arena.tls.Transport;
import arena.ui.Theme;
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
    private static final int VOLUME_UP = -36;
    private static final int VOLUME_DOWN = -37;

    private static final String TOKEN = "made-up-token-for-the-emulator-0123456789";
    private static final String DEVICE = "emulator";
    private static final String FILLER = "filler";

    private int failures;
    private int checks;
    private int screenErrors;
    private boolean started;
    private Ui ui;
    private App app;
    private Flow flow;
    private FakeEditor editor;
    private FakeCamera camera;
    private FakeSound sound;
    /* The folder the gallery looks in. */
    private String pictures;
    private volatile boolean exited;
    /* The version the app is told it is, with an updater; null for none. */
    private String version;
    private UpdateHost updateHost;
    /* What the phone was asked to install. */
    private volatile String installed;

    private static final String UPDATE_URL = "http://dl.example/f/arena/Arena.jad";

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
            browsing();
            hardening();
            fullStorage();
            numberedRecord();
            updates();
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
        check(screenErrors == 0, "screens that failed: " + screenErrors);
        System.out.println("EMUTEST DONE checks=" + checks + " failures=" + failures);
        notifyDestroyed();
    }

    private void offline() throws Exception {
        String[] stores = {App.ACCOUNT_STORE, App.CHANNEL_STORE, App.CERTIFICATE_STORE,
            App.OUTBOX_STORE, App.PHOTO_STORE, App.RECENT_STORE, App.SETTINGS_STORE,
            App.NOTE_STORE, App.CACHE_STORE, App.CACHE_LIST_STORE, "entropy"};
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

        // A video: in the grid with the pictures, sent as MP4, and never opened to look at.
        byte[] video = new byte[20000];
        Thread.sleep(1100);
        writeFile(pictures + "MOV00001.3gp", video);
        press(LEFT);
        Thread.sleep(2000);
        shot("58-grid-video");
        press('*');
        check("Gallery".equals(ui.top().title()), "no view of a video: " + ui.top().title());
        shot("58-grid-video-no-view");
        int before = server.uploaded;
        press('#');
        for (int i = 0; i < 200 && app.outbox.all().length > 0; i++) {
            Thread.sleep(50);
        }
        check(server.uploaded == video.length && before != video.length,
                "video sent whole: " + server.uploaded);
        check(server.lastPut.indexOf("Content-Type: video/mp4") > 0, "as MP4");
        check(exists(pictures + "MOV00001.3gp"), "video kept");
        TokenFile.delete(pictures + "MOV00001.3gp");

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

    /* Channels, blocks, searches and connecting, from the keys to the server. */
    private void browsing() throws Exception {
        Records.delete(App.OUTBOX_STORE);
        Records.delete(App.RECENT_STORE);
        Records.delete(App.CACHE_STORE);
        Records.delete(App.CACHE_LIST_STORE);
        final String tokenUrl = writeTokenFile(TOKEN);
        FakeAreNa server = new FakeAreNa();
        start(server);
        app.importToken();
        app.refresh();
        waitForRefresh();
        TokenFile.delete(tokenUrl);
        ui.popToRoot();

        press(DOWN);
        check("Channels".equals(ui.top().title()), "channels");
        shot("60-channels");
        press('4');
        press('9');
        press('4');
        press('7');
        shot("61-channels-search");
        press(CLEAR);
        press('0');
        press(FIRE);
        check("Channel number 1".equals(ui.top().title()), "first channel selected: "
                + ui.top().title());
        shot("62-contents-loading");
        waitForRequests(server, "images.are.na GET /pic/", 5);
        waitForRequests(server, "images.are.na GET /ey", 1);
        settle();
        shot("63-contents");
        check(server.count("api.are.na GET /v3/channels/100/contents?per=24&page=1&") == 1,
                "first page");
        check(server.count("api.are.na GET /v3/channels/100/contents?per=24&page=2&") == 0,
                "second page not yet wanted");
        // The animation, the eighth entry, is a still picture here.
        check(server.animations.size() == 0 && server.stills.size() == 1,
                "no animation in the grid");
        check(((String) server.stills.elementAt(0)).indexOf("\"toFormat\":\"jpeg\"") > 0,
                "its first frame: " + server.stills.elementAt(0));
        check(app.cache.stored() > 0, "cached");

        // Zoomed in to two columns and one, and out again.
        press('3');
        settle();
        shot("64-two-columns");
        press('3');
        settle();
        shot("65-one-column");
        check(app.gridColumns() == 1, "one column");
        press(DOWN);
        press(DOWN);
        settle();
        shot("66-one-column-link");
        press('1');
        press('1');
        press('1');
        check(app.gridColumns() == 3, "three at most");
        press(LEFT);
        press(LEFT);

        // Up from the first row are the tabs; the second says what the channel is.
        press(UP);
        shot("66b-tabs");
        press(RIGHT);
        waitForRequests(server, "api.are.na GET /v3/channels/100/followers?per=1", 1);
        waitForRequests(server, "api.are.na GET /v3/channels/100/connections?per=24&page=1&", 1);
        settle();
        shot("66c-info");
        press(DOWN);
        for (int i = 0; i < 4; i++) {
            press(DOWN);
            shotless();
        }
        shot("66d-info-channels");
        press(FIRE);
        check(ui.top().title().startsWith("A channel it is in"), "opened from the info: "
                + ui.top().title());
        press(SOFT_RIGHT);
        for (int i = 0; i < 12; i++) {
            press(UP);
            shotless();
        }
        press(LEFT);
        press(DOWN);
        settle();
        shot("66e-blocks-again");

        // Down to the end, over the page border.
        for (int i = 0; i < 6; i++) {
            press(DOWN);
            shotless();
        }
        waitForRequests(server, "api.are.na GET /v3/channels/100/contents?per=24&page=2&", 1);
        settle();
        for (int i = 0; i < 3; i++) {
            press(DOWN);
        }
        press(RIGHT);
        press(RIGHT);
        settle();
        shot("66-contents-end");
        check("30/30".length() > 0 && ui.top().title().equals("Channel number 1"), "at the end");
        for (int i = 0; i < 5; i++) {
            press(VOLUME_UP);
        }

        // A text in its square, scrolled; then the picture after it.
        press(FIRE);
        check("Text".equals(ui.top().title()), "text: " + ui.top().title());
        settle();
        shot("67-text");
        press(VOLUME_DOWN);
        press(DOWN);
        shot("68-text-scrolled");
        for (int i = 0; i < 6; i++) {
            press(VOLUME_DOWN);
            shotless();
        }
        shot("69-text-end");
        for (int i = 0; i < 9; i++) {
            press(VOLUME_UP);
            shotless();
        }
        press(RIGHT);
        check("Image".equals(ui.top().title()), "image: " + ui.top().title());
        settle();
        shot("70-image");

        // Below the square: what is known, and the channels the block is in.
        press(DOWN);
        shot("70b-image-tabs");
        press(RIGHT);
        waitForRequests(server, "api.are.na GET /v3/blocks/1002/connections?per=24&page=1&", 1);
        settle();
        press(DOWN);
        press(DOWN);
        settle();
        shot("70c-image-connections");
        press(FIRE);
        check("A channel elsewhere".equals(ui.top().title()), "opened from the block: "
                + ui.top().title());
        press(SOFT_RIGHT);
        check("Image".equals(ui.top().title()), "back at the block");
        press(UP);
        shotless();
        press(LEFT);
        shotless();
        // Up the page if need be, then onto the square.
        for (int i = 0; i < 4; i++) {
            press(VOLUME_UP);
            shotless();
        }
        press(RIGHT);
        check("Link".equals(ui.top().title()), "link: " + ui.top().title());
        settle();
        shot("71-link");
        press(RIGHT);
        shot("72-file");
        press(RIGHT);
        check("Embed".equals(ui.top().title()), "the channel is passed over: "
                + ui.top().title());
        press(RIGHT);
        press(RIGHT);
        check("Image".equals(ui.top().title()), "the animation: " + ui.top().title());
        int seen = 0;
        for (int i = 0; i < 40; i++) {
            shotless();
            int color = pixel(119, 145);
            seen |= color == 0xff0000 ? 1 : color == 0x00ff00 ? 2 : color == 0x0000ff ? 4 : 0;
            Thread.sleep(70);
        }
        check(seen == 7, "all three frames shown: " + seen);
        check(server.animations.size() == 1 && ((String) server.animations.elementAt(0))
                .indexOf("\"width\":160,") > 0, "asked for small");
        shot("73-animation");
        for (int i = 0; i < 5; i++) {
            press(LEFT);
        }
        check("Image".equals(ui.top().title()), "back to the image");

        // The channels it is in are marked; two more are added and one dropped.
        press(SOFT_LEFT);
        check("Connect".equals(ui.top().title()), "picker: " + ui.top().title());
        waitForRequests(server, "api.are.na GET /v3/blocks/1002/connections?filter=OWN&", 1);
        settle();
        shot("74-connect");
        // The first row under the cursor is a channel it is in.
        press(FIRE);
        check("-1 to apply".equals(ui.top().title()), "to be removed: " + ui.top().title());
        press(DOWN);
        press(DOWN);
        press(FIRE);
        press(DOWN);
        press(FIRE);
        check("+2 -1 to apply".equals(ui.top().title()), "changes: " + ui.top().title());
        shot("75-connect-changed");
        press(CLEAR);
        check("Connect".equals(ui.top().title()), "reverted: " + ui.top().title());
        press(UP);
        press(UP);
        press(UP);
        press(FIRE);
        press(DOWN);
        press(DOWN);
        press(FIRE);
        press(DOWN);
        press(FIRE);
        press(SOFT_LEFT);
        check("Disconnect".equals(ui.top().title()), "asks first: " + ui.top().title());
        shot("76-disconnect-question");
        press(SOFT_LEFT);
        check("Image".equals(ui.top().title()), "back at the block: " + ui.top().title());
        waitFor(server.connections, 2);
        waitFor(server.removals, 1);
        check(((String) server.connections.elementAt(0)).indexOf("\"connectable_id\":1002,") > 0,
                "the image: " + server.connections.elementAt(0));
        check("5002".equals(server.removals.elementAt(0)), "by the id it was listed with: "
                + server.removals.elementAt(0));
        check(app.recents().last.length == 2, "channels remembered");
        waitForEmptyOutbox();
        press(RIGHT);
        press('#');
        waitFor(server.connections, 4);
        check(((String) server.connections.elementAt(3)).indexOf("\"connectable_id\":1003,") > 0,
                "# connects the next one: " + server.connections.elementAt(3));
        waitForEmptyOutbox();
        shot("77-link-connected");
        press(SOFT_RIGHT);
        check("Channel number 1".equals(ui.top().title()), "grid again");

        // The cursor followed; the channel two along opens as a channel.
        press(RIGHT);
        press(RIGHT);
        press(FIRE);
        check("An inner channel".equals(ui.top().title()), "inner: " + ui.top().title());
        settle();
        shot("78-empty-channel");
        press(SOFT_RIGHT);
        press(SOFT_RIGHT);
        check("Channels".equals(ui.top().title()), "channels again");

        // A channel seen a moment ago needs no request.
        press(DOWN);
        press(FIRE);
        settle();
        int pages = server.count("api.are.na GET /v3/channels/101/contents");
        int pictures = server.count("images.are.na GET /pic/");
        press(SOFT_RIGHT);
        press(FIRE);
        settle();
        shot("79-contents-cached");
        check(server.count("api.are.na GET /v3/channels/101/contents") == pages,
                "page from the cache");
        check(server.count("images.are.na GET /pic/") == pictures, "pictures from the cache");
        check(app.cache.stored() > 0, "stored: " + app.cache.stored() + ", room "
                + new RmsBlobStore(App.CACHE_STORE).room());
        press('0');
        waitForRequests(server, "api.are.na GET /v3/channels/101/contents", pages + 1);
        press(SOFT_RIGHT);

        // The tabs, and the user's blocks.
        press(RIGHT);
        settle();
        shot("80-channels-network");
        press(RIGHT);
        shot("81-channels-all");
        press(RIGHT);
        press(UP);
        shot("82-channels-search-row");
        press(FIRE);
        check("Search my blocks".equals(editor.title), "asks for words: " + editor.title);
        editor.type("old phone");
        editor.done();
        check("old phone".equals(ui.top().title()), "results: " + ui.top().title());
        settle();
        shot("83-search");
        check(server.count("api.are.na GET /v3/search?query=old%20phone&type=Block&scope=my"
                + "&sort=score_desc&") == 1, "best match first");
        press('#');
        settle();
        shot("84-search-newest");
        check(server.count("api.are.na GET /v3/search?query=old%20phone&type=Block&scope=my"
                + "&sort=created_at_desc&") == 1, "newest first");
        press(SOFT_RIGHT);
        press(SOFT_RIGHT);
        check(ui.top() instanceof HomeScreen, "home");

        // Channels elsewhere, found from the picker.
        press(UP);
        editor.type("For a channel elsewhere");
        editor.done();
        press(CLEAR);
        press('9');
        press('9');
        press('9');
        shot("85-picker-no-match");
        press(RIGHT);
        waitForRequests(server, "api.are.na GET /v3/search?query=*&type=Channel&scope=following",
                1);
        settle();
        shot("86-picker-network");
        // The cursor starts on the search row.
        press(DOWN);
        press(FIRE);
        check("1 selected".equals(ui.top().title()), "followed one marked: " + ui.top().title());
        shot("87-picker-network-marked");
        press(RIGHT);
        shot("88-picker-all");
        press(FIRE);
        check("Search channels".equals(editor.title), "asks for words");
        editor.type("gardens");
        editor.done();
        settle();
        shot("89-picker-all-found");
        check(server.count("api.are.na GET /v3/search?query=gardens&type=Channel&scope=all") == 1,
                "everywhere");
        press(LEFT);
        waitForRequests(server,
                "api.are.na GET /v3/search?query=gardens&type=Channel&scope=following", 1);
        settle();
        shot("89b-picker-query");
        press(CLEAR);
        settle();
        shot("89c-picker-cleared");
        check("1 selected".equals(ui.top().title()), "marks kept: " + ui.top().title());
        press(LEFT);
        check("1 selected".equals(ui.top().title()), "still marked: " + ui.top().title());
        shot("90-picker-found");
        press(SOFT_LEFT);
        waitFor(server.blocks, 1);
        check(((String) server.blocks.elementAt(0)).indexOf("\"channels\":[{\"id\":901}]") > 0,
                "sent there: " + server.blocks.elementAt(0));
        check(app.channels().size() == 41 && app.channels().find(901) != null, "kept");
        app.refresh();
        waitForRefresh();
        check(app.channels().size() == 41 && app.channels().find(901).found,
                "still there after a refresh");
        waitForEmptyOutbox();

        // A failure can be tried again, in a channel not seen before.
        server.mode = FakeAreNa.REJECTING;
        press(DOWN);
        press(DOWN);
        press(DOWN);
        press(DOWN);
        press(FIRE);
        settle();
        shot("91-contents-refused");
        server.mode = FakeAreNa.NORMAL;
        int before = server.count("api.are.na GET /v3/channels/");
        press(SOFT_LEFT);
        waitForRequests(server, "api.are.na GET /v3/channels/", before + 1);
        settle();
        shot("92-contents-retried");

        // A connection that cannot be made yet waits in the outbox.
        server.mode = FakeAreNa.SILENT;
        press(SOFT_LEFT);
        settle();
        shot("93-connect-checking");
        press(DOWN);
        press(DOWN);
        press(FIRE);
        press(SOFT_LEFT);
        check(app.outbox.all().length == 1 && app.outbox.all()[0].kind == Item.CONNECT, "queued: "
                + ui.top().title());
        shot("94-contents-queued");
        press(SOFT_RIGHT);
        press(SOFT_RIGHT);
        press(SOFT_LEFT);
        press(FIRE);
        shot("95-outbox-connect");
        press(FIRE);
        shot("96-item-connect");
        press(UP);
        press(FIRE);
        shot("97-delete-connect");
        press(SOFT_LEFT);
        check(app.outbox.all().length == 0, "dropped");
        press(SOFT_RIGHT);
        press(SOFT_LEFT);
        press(DOWN);
        press(DOWN);
        press(DOWN);
        press(DOWN);
        shot("98-menu");
        press(FIRE);
        check(Theme.isDark(), "dark theme");
        shot("99-menu-dark");
        press(DOWN);
        check(app.cacheLimit() == 1024, "a megabyte to begin with");
        press(FIRE);
        check(app.cacheLimit() == 2048, "the next limit");
        shot("99b-menu-limit");
        press(DOWN);
        press(FIRE);
        check(app.cache.stored() == 0, "cache cleared: " + app.cache.stored());
        // About says how much room there is.
        press(UP);
        press(UP);
        press(UP);
        press(UP);
        press(UP);
        press(UP);
        press(UP);
        press(FIRE);
        check("About".equals(ui.top().title()), "about: " + ui.top().title());
        settle();
        shot("99c-about");
        check(ui.failure() == null, "no screen failed: " + ui.failure());
        ui.popToRoot();

        // The screens in the dark, and the choice kept for the next start.
        server.mode = FakeAreNa.NORMAL;
        shot("d0-home");
        press(DOWN);
        shot("d1-channels");
        press(FIRE);
        settle();
        shot("d2-contents");
        press(UP);
        press(RIGHT);
        settle();
        shot("d3-info");
        press(LEFT);
        press(DOWN);
        shotless();
        press(FIRE);
        settle();
        shot("d4-text");
        press(SOFT_LEFT);
        settle();
        shot("d5-connect");
        ui.popToRoot();
        app.shutdown();
        start(new FakeAreNa());
        check(Theme.isDark(), "dark after a restart");
        press(SOFT_LEFT);
        press(DOWN);
        press(DOWN);
        press(DOWN);
        press(DOWN);
        press(FIRE);
        check(!Theme.isDark(), "light again");
        ui.popToRoot();
        app.shutdown();
    }

    /* No network, little memory, and what would drain the battery. */
    private void hardening() throws Exception {
        Records.delete(App.OUTBOX_STORE);
        Records.delete(App.PHOTO_STORE);
        final String tokenUrl = writeTokenFile(TOKEN);
        FakeAreNa server = new FakeAreNa();
        start(server);
        app.importToken();
        app.refresh();
        waitForRefresh();
        TokenFile.delete(tokenUrl);
        ui.popToRoot();
        app.setGridColumns(3);

        // Offline, a channel not seen before says so, and so does the outbox.
        app.cache.clear();
        server.mode = FakeAreNa.OFFLINE;
        press(DOWN);
        press(FIRE);
        for (int i = 0; i < 15; i++) {
            settle();
        }
        shot("h0-offline-channel");
        ui.popToRoot();
        press(UP);
        editor.type("Written offline");
        editor.done();
        press(CLEAR);
        press(FIRE);
        press(SOFT_LEFT);
        for (int i = 0; i < 100 && app.uploader.retryIn() == 0; i++) {
            Thread.sleep(100);
        }
        check("No connection".equals(app.uploader.problem()),
                "waiting: " + app.sendStatus());
        shot("h1-offline-home");
        press(SOFT_LEFT);
        press(UP);
        press(FIRE);
        shot("h2-offline-about");
        ui.popToRoot();

        // Back on the network, the first reply sends what waits, before its time.
        server.mode = FakeAreNa.NORMAL;
        Thread.sleep(5500);
        int left = app.uploader.retryIn();
        check(left > 2 && app.uploader.sentCount() == 0, "still pausing: " + left);
        press(DOWN);
        press(FIRE);
        for (int i = 0; i < 20 && app.uploader.sentCount() == 0; i++) {
            shotless();
            Thread.sleep(100);
        }
        check(app.uploader.sentCount() == 1, "sent when the network answered");

        // Screens give up their pictures for memory, and get them back.
        settle();
        int before = pixel(40, 90);
        press(FIRE);
        settle();
        press(SOFT_LEFT);
        settle();
        flow.makeRoom();
        press(SOFT_RIGHT);
        settle();
        press(SOFT_RIGHT);
        settle();
        check(pixel(40, 90) == before && ui.failure() == null, "pictures back after making room");
        shot("h3-after-making-room");
        ui.popToRoot();

        // A camera left alone is switched off.
        flow.setIdleLimit(1500);
        press(FIRE);
        waitFor(camera, 1, 0);
        Thread.sleep(500);
        check(camera.closed == 0, "on for a while");
        waitFor(camera, 1, 1);
        check("Camera".equals(ui.top().title()), "the screen stays");
        shot("h4-camera-paused");
        press(FIRE);
        waitFor(camera, 2, 1);
        press(CAMERA);
        waitForTitle("Photo");
        waitFor(camera, 2, 2);
        // "Retake" starts a camera that is on, with its own time to run.
        press(SOFT_RIGHT);
        waitFor(camera, 3, 2);
        ui.popToRoot();
        waitFor(camera, 3, 3);
        check(app.outbox.all().length == 0, "nothing kept");

        // An animation stands still when left alone, and moves again at a key.
        openAnimation();
        check(movement(1000) > 1, "moving");
        Thread.sleep(1500);
        check(movement(800) == 1, "still when left alone");
        press(UP);
        check(movement(1000) > 1, "moving again after a key");
        ui.popToRoot();

        // Nor does it move under something else.
        flow.setIdleLimit(60000);
        openAnimation();
        check(movement(1000) > 1, "moving");
        Display.getDisplay(this).setCurrent(new Form("A question"));
        Thread.sleep(700);
        check(movement(800) == 1, "still while covered");
        Display.getDisplay(this).setCurrent(ui);
        Thread.sleep(300);
        check(movement(1000) > 1, "moving once uncovered");
        ui.popToRoot();
        app.shutdown();
        ui.close();
    }

    /* From home to the block that moves, the eighth of the first channel. */
    private void openAnimation() throws InterruptedException {
        press(DOWN);
        press(FIRE);
        settle();
        press(DOWN);
        press(DOWN);
        press(RIGHT);
        press(FIRE);
        settle();
        check("Image".equals(ui.top().title()), "the animation: " + ui.top().title());
    }

    /* How many of the animation's three colours are seen in this time. */
    private int movement(int milliseconds) throws InterruptedException {
        boolean[] seen = new boolean[3];
        long until = System.currentTimeMillis() + milliseconds;
        while (System.currentTimeMillis() < until) {
            int color = pixel(119, 145);
            seen[0] |= color == 0xff0000;
            seen[1] |= color == 0x00ff00;
            seen[2] |= color == 0x0000ff;
            Thread.sleep(40);
        }
        return (seen[0] ? 1 : 0) + (seen[1] ? 1 : 0) + (seen[2] ? 1 : 0);
    }

    /* Takes up all the room there is for record stores, to the last few bytes. */
    private static void fill() throws Exception {
        RecordStore filler = RecordStore.openRecordStore(FILLER, true);
        try {
            for (int size = 256 * 1024; size >= 16; size /= 2) {
                byte[] block = new byte[size];
                try {
                    while (true) {
                        filler.addRecord(block, 0, size);
                    }
                } catch (RecordStoreException full) {
                    System.out.println("full at " + size + ": " + full);
                }
            }
            System.out.println("room left: " + filler.getSizeAvailable());
        } finally {
            filler.closeRecordStore();
        }
    }

    /* Everything that writes, with no room to write to. Nothing may crash. */
    private void fullStorage() throws Exception {
        Records.delete(App.OUTBOX_STORE);
        Records.delete(App.PHOTO_STORE);
        Records.delete(App.SETTINGS_STORE);
        Records.delete(FILLER);
        final String tokenUrl = writeTokenFile(TOKEN);
        FakeAreNa server = new FakeAreNa();
        start(server);
        app.importToken();
        app.refresh();
        waitForRefresh();
        TokenFile.delete(tokenUrl);
        ui.popToRoot();
        // Something in the cache, as there would be.
        press(DOWN);
        press(FIRE);
        settle();
        ui.popToRoot();
        int channels = app.channels().size();
        app.outbox.add("kept", 1, "A note from before", null);
        fill();
        try {
            press(RIGHT);
            press(FIRE);
            Thread.sleep(900);
            release(FIRE);
            waitForClosed(1);
            Thread.sleep(500);
            System.out.println("after recording: " + ui.top().title());
            shot("e0-voice-full");
            // The cache made room, or there is a message; then home.
            for (int i = 0; i < 4 && !(ui.top() instanceof HomeScreen); i++) {
                press(SOFT_RIGHT);
                shotless();
            }
            check(ui.top() instanceof HomeScreen, "home after a recording with no room");
            shot("e1-home-full");
            check(ui.failure() == null, "no screen failed: " + ui.failure());
            fill();

            press(RIGHT);
            press(FIRE);
            Thread.sleep(900);
            release(FIRE);
            waitForClosed(2);
            Thread.sleep(500);
            shot("e2-voice-full-again");
            System.out.println("second: " + ui.top().title() + ", in the outbox " + app.outbox.all().length);
            press(SOFT_RIGHT);
            shot("e3-home-full");

            // A note, a photo, settings and browsing.
            press(UP);
            editor.type("A note with no room");
            editor.done();
            shot("e4-note-full");
            ui.popToRoot();
            press(FIRE);
            waitFor(camera, 1, 0);
            press(CAMERA);
            Thread.sleep(800);
            shot("e5-photo-full");
            ui.popToRoot();
            app.nextPhotoSize();
            app.setGridColumns(2);
            app.toggleTheme();
            app.toggleTheme();
            app.toggleVoiceQuality();
            app.keepNoteDraft("kept?");
            app.refresh();
            waitForRefresh();
            shot("e6-home-refreshed");
            String refreshed = app.status();
            System.out.println("refresh with no room: " + refreshed);
            check(refreshed == null || refreshed.indexOf("Network") < 0,
                    "no room is not told as a network failure: " + refreshed);
            press(DOWN);
            press(DOWN);
            press(FIRE);
            settle();
            shot("e7-contents-full");
            ui.popToRoot();
            press(SOFT_LEFT);
            shot("e8-menu-full");
            ui.popToRoot();
            app.shutdown();

            // A start with no room: nothing stored may seem lost.
            fill();
            start(new FakeAreNa());
            shot("e9-restart-full");
            check(app.account() != null && app.entropy.isReady(),
                    "still set up: " + app.status());
            check(app.channels() != null && app.channels().size() == channels,
                    "channels kept");
            check(app.outbox.all().length >= 1, "outbox kept: " + app.status());
            press(RIGHT);
            shotless();
            press(SOFT_RIGHT);
            shotless();
            check(ui.failure() == null, "no screen failed after the restart: " + ui.failure());
            ui.popToRoot();
            // Room again: no restart is needed for the list to be stored.
            Records.delete(FILLER);
            app.refresh();
            waitForRefresh();
            String again = app.status();
            check(again == null || (again.indexOf("No room") < 0 && again.indexOf("Could not store") < 0),
                    "the channel list is stored once there is room: " + again);
            check(app.channels() != null, "channels after room is made");
            app.shutdown();
        } finally {
            Records.delete(FILLER);
        }
    }

    /* A store whose only record is not number 1, as a write with no room can leave it. */
    private void numberedRecord() throws Exception {
        String name = "emu-numbered";
        Records.delete(name);
        RecordStore store = RecordStore.openRecordStore(name, true);
        store.addRecord(new byte[] {1}, 0, 1);
        store.addRecord(new byte[] {2, 2}, 0, 2);
        store.deleteRecord(1);
        store.closeRecordStore();
        byte[] read = Records.read(name);
        check(read != null && read.length == 2, "the record is found by what it is, not its number");
        Records.write(name, new byte[] {3, 3, 3});
        read = Records.read(name);
        check(read != null && read.length == 3, "and written where it is");
        Records.delete(name);
    }

    /* The colour the screen has at this point. */
    private int pixel(int x, int y) {
        Image image = Image.createImage(240, 320);
        ui.render(image.getGraphics(), 240, 320);
        int[] one = new int[1];
        image.getRGB(one, 0, 1, x, y, 1, 1);
        return one[0] & 0xffffff;
    }

    /* Time for what has been asked for to arrive and be shown. */
    private void settle() throws InterruptedException {
        for (int i = 0; i < 4; i++) {
            shotless();
            Thread.sleep(300);
        }
    }

    /* Draws the screen, which is what asks for pictures and further pages. */
    private void shotless() {
        ui.render(Image.createImage(240, 320).getGraphics(), 240, 320);
    }

    private void waitForRequests(FakeAreNa server, String start, int count)
            throws InterruptedException {
        for (int i = 0; i < 100 && server.count(start) < count; i++) {
            shotless();
            Thread.sleep(50);
        }
        check(server.count(start) >= count, count + " requests " + start + ", got "
                + server.count(start));
    }

    private void waitFor(Vector bodies, int count) throws InterruptedException {
        for (int i = 0; i < 100 && bodies.size() < count; i++) {
            Thread.sleep(50);
        }
        check(bodies.size() == count, count + " requests, got " + bodies.size());
    }

    private void waitForEmptyOutbox() throws InterruptedException {
        for (int i = 0; i < 100 && app.outbox.all().length > 0; i++) {
            Thread.sleep(50);
        }
        check(app.outbox.all().length == 0, "outbox empty");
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
        if (version != null) {
            updateHost = new UpdateHost();
            app.updates.configure(UPDATE_URL, version, updateHost);
            final App running = app;
            app.setInstaller(new App.Installer() {
                public boolean install(String url) {
                    installed = url;
                    running.shutdown();
                    exited = true;
                    return true;
                }
            });
        }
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

    /* A newer version is published: asked about, put off, installed. */
    private void updates() throws Exception {
        Records.delete(App.UPDATE_STORE);
        version = "0.11.0";
        installed = null;
        start(new FakeAreNa());
        waitForTitle("Update");
        check(updateHost.requests == 1, "asked at the start: " + updateHost.requests);
        shot("u1-update-asked");
        press(SOFT_LEFT);
        Thread.sleep(200);
        check("Update".equals(ui.top().title()) && installed == null,
                "a press just as it appears does not install");
        press(SOFT_RIGHT);
        check(ui.top() instanceof HomeScreen && !exited, "later, and still running");
        shot("u2-home-update");
        press(SOFT_LEFT);
        check("Menu".equals(ui.top().title()), "menu");
        shot("u3-menu-update");
        press(FIRE);
        waitForTitle("Update");
        waitForCheck();
        press(SOFT_LEFT);
        waitForInstall();

        // Days later it asks again, and a key meant for the home screen is not lost.
        app.updates.asked(System.currentTimeMillis() - Updates.SILENCE);
        installed = null;
        start(new FakeAreNa());
        waitForTitle("Update");
        press(DOWN);
        check("Channels".equals(ui.top().title()), "the key did its work: " + ui.top().title());
        press(SOFT_RIGHT);
        Thread.sleep(200);
        check(ui.top() instanceof HomeScreen && installed == null, "and it is not asked again");
        app.shutdown();

        app.updates.asked(System.currentTimeMillis() - Updates.SILENCE);
        start(new FakeAreNa());
        waitForTitle("Update");
        Thread.sleep(1100);
        press(SOFT_LEFT);
        waitForInstall();

        // As the published version: no question, no mark, and asking says so.
        version = "0.11.9";
        app.updates.asked(0);
        start(new FakeAreNa());
        Thread.sleep(300);
        check(ui.top() instanceof HomeScreen && app.updates.ready() == null, "up to date");
        press(SOFT_LEFT);
        press(UP);
        press(UP);
        press(FIRE);
        waitForTitle("Update");
        waitForCheck();
        check("ok".equals(app.updates.status()), "asked when wanted: " + app.updates.status());
        shot("u4-update-latest");
        press(SOFT_RIGHT);
        press(SOFT_LEFT);
        press(UP);
        press(FIRE);
        check("About".equals(ui.top().title()), "about: " + ui.top().title());
        shot("u5-about");
        app.shutdown();
        version = null;
    }

    private void waitForCheck() throws InterruptedException {
        Thread.sleep(50);
        for (int i = 0; i < 100 && app.updates.isChecking(); i++) {
            Thread.sleep(50);
        }
        check(!app.updates.isChecking(), "check finished");
    }

    private void waitForInstall() throws InterruptedException {
        for (int i = 0; i < 100 && !exited; i++) {
            Thread.sleep(50);
        }
        check(UPDATE_URL.equals(installed) && exited, "installed and left: " + installed);
    }

    /* Hands out the JAD of a made-up version 0.11.9. */
    private static final class UpdateHost implements Dialer {
        volatile int requests;

        public Link dial(String host, int port) {
            return new Link() {
                private InputStream answer = new ByteArrayInputStream(new byte[0]);

                public InputStream input() {
                    return new InputStream() {
                        public int read() throws IOException {
                            return answer.read();
                        }

                        public int read(byte[] b, int off, int len) throws IOException {
                            return answer.read(b, off, len);
                        }
                    };
                }

                public OutputStream output() {
                    return new OutputStream() {
                        public void write(int b) {
                        }

                        public void flush() throws IOException {
                            requests++;
                            String jad = "MIDlet-Name: Are.na\r\nMIDlet-Version: 0.11.9\r\n"
                                    + "MIDlet-Vendor: Arena J2ME\r\nMIDlet-Jar-Size: 400000\r\n"
                                    + "Arena-Note: Made up for the emulator\r\n";
                            answer = new ByteArrayInputStream(("HTTP/1.1 200 OK\r\n"
                                    + "Content-Length: " + jad.length() + "\r\n\r\n" + jad)
                                    .getBytes());
                        }
                    };
                }

                public void expectTraffic(boolean expected) {
                }

                public void allowDelay(int milliseconds) {
                }

                public void close() {
                }
            };
        }
    }

    private void press(int code) throws InterruptedException {
        // Key presses in the same millisecond count once.
        Thread.sleep(3);
        noteErrors();
        ui.handleKey(code);
        noteErrors();
    }

    /* A screen that failed says so until the next key. */
    private void noteErrors() {
        if (ui.failure() != null) {
            screenErrors++;
            System.out.println("FAIL " + ui.failure());
        }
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
