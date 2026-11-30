package arena.midlet;

import arena.app.App;
import arena.app.HomeScreen;
import arena.app.SetupScreen;
import arena.net.Dialer;
import arena.net.MidpSocketTransport;
import arena.net.TlsDialer;
import arena.net.TransportFactory;
import arena.store.Entropy;
import arena.tls.CertificateCache;
import arena.tls.PinnedVerifier;
import arena.tls.Transport;
import arena.ui.Ui;
import javax.microedition.lcdui.Display;
import javax.microedition.midlet.MIDlet;

/** Connects the app to the phone and opens the home screen. */
public final class ArenaMidlet extends MIDlet {
    /* Milliseconds of silence after which a connection is given up. */
    private static final int STALL_TIMEOUT = 30000;

    private App app;
    private Ui ui;

    protected void startApp() {
        if (ui != null) {
            Display.getDisplay(this).setCurrent(ui);
            return;
        }
        Entropy entropy = new Entropy();
        CertificateCache certificates = new CertificateCache();
        Dialer dialer = new TlsDialer(new TransportFactory() {
            public Transport newTransport() {
                return new MidpSocketTransport();
            }
        }, entropy, new PinnedVerifier(certificates), STALL_TIMEOUT);
        app = new App(entropy, certificates, dialer, deviceKey());
        ui = new Ui(app);
        app.setListener(new Runnable() {
            public void run() {
                ui.repaint();
            }
        });
        app.load();
        ui.push(new HomeScreen(app, new Runnable() {
            public void run() {
                app.shutdown();
                notifyDestroyed();
            }
        }));
        if (app.account() == null) {
            ui.push(new SetupScreen(app));
        }
        Display.getDisplay(this).setCurrent(ui);
        app.refreshIfStale();
    }

    protected void pauseApp() {
    }

    protected void destroyApp(boolean unconditional) {
        if (app != null) {
            app.shutdown();
        }
    }

    private static String deviceKey() {
        String imei = System.getProperty("com.sonyericsson.imei");
        return imei == null ? "" : imei;
    }
}
