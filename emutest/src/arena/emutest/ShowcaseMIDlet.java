package arena.emutest;

import arena.app.App;
import arena.app.Flow;
import arena.app.HomeScreen;
import arena.app.SetupScreen;
import arena.files.Gallery;
import arena.store.Entropy;
import arena.store.Records;
import arena.store.TokenFile;
import arena.tls.CertificateCache;
import arena.ui.Theme;
import arena.ui.Ui;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Enumeration;
import java.util.Vector;
import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;
import javax.microedition.io.file.FileSystemRegistry;
import javax.microedition.lcdui.Display;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;
import javax.microedition.midlet.MIDlet;

/**
 * Walks through the app's main screens against the made-up channels of
 * {@link Showcase} and prints pictures of them, for a presentation.
 * tools\showcase.ps1 runs it and turns the output into PNG files.
 */
public final class ShowcaseMIDlet extends MIDlet implements Runnable {
    private static final int SOFT_LEFT = -6;
    private static final int SOFT_RIGHT = -7;
    private static final int UP = -1;
    private static final int DOWN = -2;
    private static final int LEFT = -3;
    private static final int RIGHT = -4;
    private static final int CLEAR = -8;
    private static final int CAMERA = -24;
    private static final int FIRE = -5;
    private static final String TOKEN = "made-up-token-for-the-showcase-0123456789";

    private boolean started;
    private Ui ui;
    private App app;
    private FakeEditor editor;
    private FakeCamera camera;
    private String pictures;
    private FakeAreNa server;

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
            tour();
        } catch (Throwable e) {
            System.out.println("FAIL " + e);
            e.printStackTrace();
        }
        System.out.println("SHOWCASE DONE");
        notifyDestroyed();
    }

    private void tour() throws Exception {
        String[] stores = {App.ACCOUNT_STORE, App.CHANNEL_STORE, App.CERTIFICATE_STORE,
            App.OUTBOX_STORE, App.PHOTO_STORE, App.RECENT_STORE, App.SETTINGS_STORE,
            App.NOTE_STORE, App.CACHE_STORE, App.CACHE_LIST_STORE, "entropy"};
        for (int i = 0; i < stores.length; i++) {
            Records.delete(stores[i]);
        }
        String tokenUrl = writeTokenFile(TOKEN);
        server = new FakeAreNa();
        server.showcase = new Showcase();
        start();
        shot("01-welcome");
        for (int i = 0; i < 40; i++) {
            press('1' + i % 9);
        }
        shot("02-ready");
        press(SOFT_LEFT);
        waitForTitle("Token imported");
        waitForRefresh();
        shot("03-imported");
        press(SOFT_LEFT);
        for (int i = 0; i < 100 && exists(tokenUrl); i++) {
            Thread.sleep(50);
        }
        shot("04-home");

        // Channels, and a search on the keypad.
        press(DOWN);
        settle();
        shot("05-channels");
        press('6');
        press('6');
        press('6');
        shot("06-channels-search");
        press(CLEAR);
        press('0');

        // The first channel: a grid, then fewer columns.
        press(FIRE);
        settle();
        settle();
        shot("07-grid");
        press('3');
        settle();
        shot("08-grid-two-columns");
        press('3');
        settle();
        shot("09-grid-one-column");
        press('1');
        press('1');
        settle();

        // Blocks: a picture, its tabs, a text, a link, a recording.
        press(FIRE);
        settle();
        settle();
        shot("10-block-picture");
        press(DOWN);
        shot("11-block-info");
        press(RIGHT);
        settle();
        press(DOWN);
        settle();
        shot("12-block-channels");
        press(SOFT_RIGHT);
        press(RIGHT);
        press(FIRE);
        settle();
        shot("13-block-text");
        press(RIGHT);
        press(RIGHT);
        settle();
        shot("14-block-link");
        press(RIGHT);
        press(RIGHT);
        settle();
        shot("15-block-recording");
        press(SOFT_RIGHT);

        // Connecting a block to channels.
        press(FIRE);
        settle();
        press(SOFT_LEFT);
        settle();
        settle();
        for (int i = 0; i < 4; i++) {
            press(DOWN);
        }
        press(FIRE);
        press(DOWN);
        press(FIRE);
        shot("16-connect");
        press(CLEAR);
        press(SOFT_RIGHT);
        press(SOFT_RIGHT);

        // What the channel is.
        for (int i = 0; i < 4; i++) {
            press(UP);
        }
        press(RIGHT);
        settle();
        shot("17-channel-info");
        press(SOFT_RIGHT);
        // Voice memos that became text blocks.
        press(DOWN);
        press(DOWN);
        press(FIRE);
        settle();
        settle();
        shot("17b-memo-archive");
        press(FIRE);
        settle();
        shot("17c-memo-text");
        press(SOFT_RIGHT);
        press(SOFT_RIGHT);
        press(RIGHT);
        settle();
        shot("18-channels-network");
        press(LEFT);

        // Search: words typed in the editor, results in a grid.
        press(UP);
        press(FIRE);
        editor.type("poster");
        editor.done();
        settle();
        settle();
        shot("19-search-results");
        press(SOFT_RIGHT);
        press(SOFT_RIGHT);

        // Capture: gallery, camera, voice, a note.
        press(LEFT);
        Thread.sleep(2500);
        shot("20-gallery");
        press('*');
        Thread.sleep(800);
        shot("21-gallery-picture");
        press(SOFT_RIGHT);
        press(SOFT_RIGHT);
        press(FIRE);
        Thread.sleep(600);
        press(CAMERA);
        waitForTitle("Photo");
        Thread.sleep(800);
        shot("22-photo-review");
        press(SOFT_LEFT);
        settle();
        shot("23-send-to");
        press(DOWN);
        press(FIRE);
        press(DOWN);
        press(FIRE);
        shot("24-send-to-marked");
        press(SOFT_LEFT);
        Thread.sleep(1500);
        shot("25-home-after-send");
        press(RIGHT);
        Thread.sleep(200);
        shot("26-voice");
        press(FIRE);
        Thread.sleep(2500);
        shot("27-recording");
        ui.handleRelease(FIRE);
        Thread.sleep(800);
        shot("28-voice-review");
        press(SOFT_RIGHT);
        press(SOFT_RIGHT);
        press(SOFT_RIGHT);

        // Menu, About, and the dark theme.
        press(SOFT_LEFT);
        shot("30-menu");
        press(SOFT_RIGHT);
        app.toggleTheme();
        press(DOWN);
        settle();
        shot("31-dark-channels");
        press(FIRE);
        settle();
        settle();
        shot("32-dark-grid");
        press(FIRE);
        settle();
        settle();
        shot("33-dark-block");
        press(SOFT_RIGHT);
        press(SOFT_RIGHT);
        press(SOFT_RIGHT);
        shot("34-dark-home");
        app.toggleTheme();
    }

    private void start() {
        if (pictures == null) {
            pictures = "file:///" + FileSystemRegistry.listRoots().nextElement() + "arena-pictures/";
        }
        app = new App(new Entropy(), new CertificateCache(), server, "emulator");
        ui = new Ui(app);
        editor = new FakeEditor();
        camera = new FakeCamera();
        try {
            camera.photo = Showcase.resource("camera.jpg");
            filmRoll();
        } catch (IOException e) {
            System.out.println("FAIL " + e);
        }
        Flow flow = new Flow(app, ui, editor, camera, new FakeSound(), new Gallery(new String[] {pictures}));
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
            }
        }));
        if (app.account() == null) {
            ui.push(new SetupScreen(app));
        }
        Display.getDisplay(this).setCurrent(ui);
    }

    /* The pictures on the phone: the list says which the JAR holds. */
    private void filmRoll() throws IOException {
        folder(pictures);
        deleteIn(pictures);
        String list = new String(Showcase.resource("files.txt")).trim();
        int from = 0;
        for (int i = 0; from <= list.length(); i++) {
            int to = list.indexOf('\n', from);
            if (to < 0) {
                to = list.length();
            }
            String name = list.substring(from, to).trim();
            from = to + 1;
            writeFile(pictures + "W910i-20261201-" + (1700 + i * 7) + ".jpg", Showcase.resource(name));
        }
    }

    private void press(int code) throws InterruptedException {
        Thread.sleep(3);
        ui.handleKey(code);
        if (ui.failure() != null) {
            System.out.println("FAIL " + ui.failure());
        }
    }

    private void settle() throws InterruptedException {
        for (int i = 0; i < 4; i++) {
            ui.render(Image.createImage(240, 320).getGraphics(), 240, 320);
            Thread.sleep(300);
        }
    }

    private void waitForTitle(String title) throws InterruptedException {
        for (int i = 0; i < 200 && !title.equals(ui.top().title()); i++) {
            Thread.sleep(50);
        }
    }

    private void waitForRefresh() throws InterruptedException {
        Thread.sleep(50);
        for (int i = 0; i < 200 && app.isRefreshing(); i++) {
            Thread.sleep(50);
        }
    }

    private static String writeTokenFile(String text) throws IOException {
        TokenFile old = TokenFile.find();
        while (old != null) {
            TokenFile.delete(old.url);
            old = TokenFile.find();
        }
        String folder = "file:///" + FileSystemRegistry.listRoots().nextElement() + "other/";
        folder(folder);
        String url = folder + TokenFile.NAME;
        writeFile(url, text.getBytes());
        return url;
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

    private static void deleteIn(String url) throws IOException {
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
            TokenFile.delete(url + names.elementAt(i));
        }
    }

    private static boolean exists(String url) throws IOException {
        FileConnection file = (FileConnection) Connector.open(url, Connector.READ);
        try {
            return file.exists();
        } finally {
            file.close();
        }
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
                line.append(' ').append(n).append(':').append(Integer.toHexString(row[x] & 0xffffff));
                x += n;
            }
            System.out.println(line.toString());
        }
    }
}
