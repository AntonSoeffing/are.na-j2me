package arena.emutest;

import arena.api.ArenaApi;
import arena.app.App;
import arena.app.HomeScreen;
import arena.app.SetupScreen;
import arena.net.Dialer;
import arena.net.HttpClient;
import arena.net.HttpResponse;
import arena.net.HttpStatusException;
import arena.net.MidpSocketTransport;
import arena.net.ResponseHandler;
import arena.net.TlsDialer;
import arena.net.TransportFactory;
import arena.store.Entropy;
import arena.store.Records;
import arena.store.TokenFile;
import arena.tls.CertificateCache;
import arena.tls.PinnedVerifier;
import arena.tls.Transport;
import arena.ui.Ui;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Enumeration;
import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;
import javax.microedition.io.file.FileSystemRegistry;
import javax.microedition.lcdui.Display;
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
    private static final int FIRE = -5;
    private static final int VOLUME_DOWN = -37;

    private static final String TOKEN = "made-up-token-for-the-emulator-0123456789";
    private static final String DEVICE = "emulator";

    private int failures;
    private int checks;
    private boolean started;
    private Ui ui;
    private App app;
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
        } catch (Throwable e) {
            check(false, "stopped: " + e);
            e.printStackTrace();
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
        String[] stores = {App.ACCOUNT_STORE, App.CHANNEL_STORE, App.CERTIFICATE_STORE, "entropy"};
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

        press(UP);
        shot("06-home-notice");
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
        exited = false;
        app = new App(new Entropy(), new CertificateCache(), dialer, DEVICE);
        ui = new Ui(app);
        final Ui canvas = ui;
        app.setListener(new Runnable() {
            public void run() {
                canvas.repaint();
            }
        });
        app.load();
        ui.push(new HomeScreen(app, new Runnable() {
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
