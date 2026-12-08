package arena.midlet;

import arena.app.App;
import arena.app.Flow;
import arena.app.HomeScreen;
import arena.app.SetupScreen;
import arena.capture.Camera;
import arena.capture.CameraFactory;
import arena.capture.MmapiCamera;
import arena.capture.MmapiSound;
import arena.files.Gallery;
import arena.net.MidpSocketTransport;
import arena.net.PlainDialer;
import arena.net.TlsDialer;
import arena.net.TransportFactory;
import arena.store.Entropy;
import arena.tls.CertificateCache;
import arena.tls.PinnedVerifier;
import arena.tls.Transport;
import arena.ui.TextBoxEditor;
import arena.ui.Ui;
import javax.microedition.io.ConnectionNotFoundException;
import javax.microedition.lcdui.Display;
import javax.microedition.midlet.MIDlet;

/**
 * Connects the app to the phone and opens the home screen. It is the only entry
 * in the suite: with more than one, the phone asks which to start every time.
 */
public final class ArenaMidlet extends MIDlet {
    /* Milliseconds of silence after which a connection is given up. */
    private static final int STALL_TIMEOUT = 30000;

    private App app;
    private Ui ui;
    private TextBoxEditor editor;
    private Flow flow;

    protected void startApp() {
        Display display = Display.getDisplay(this);
        if (ui != null) {
            // Resumed: an open editor must stay in front.
            if (editor.current() == null) {
                display.setCurrent(ui);
            }
            return;
        }
        app = create();
        // The address is a line of the JAD, put there by the build.
        app.updates.configure(getAppProperty("Arena-Update"), getAppProperty("MIDlet-Version"),
                new PlainDialer(sockets(), STALL_TIMEOUT));
        app.setInstaller(new App.Installer() {
            public boolean install(String url) {
                try {
                    // The phone downloads it and asks; some only once the app has gone.
                    platformRequest(url);
                } catch (ConnectionNotFoundException e) {
                    return false;
                } catch (SecurityException e) {
                    return false;
                }
                close();
                notifyDestroyed();
                return true;
            }
        });
        ui = new Ui(app);
        // Not the field: threads may still report after close() has cleared it.
        final Ui canvas = ui;
        app.setListener(new Runnable() {
            public void run() {
                canvas.repaint();
            }
        });
        editor = new TextBoxEditor(display, ui);
        flow = new Flow(app, ui, editor, new CameraFactory() {
            public Camera newCamera() {
                return new MmapiCamera();
            }
        }, new MmapiSound(), new Gallery(Gallery.phoneFolders()));
        ui.push(new HomeScreen(flow, new Runnable() {
            public void run() {
                close();
                notifyDestroyed();
            }
        }));
        if (app.account() == null) {
            ui.push(new SetupScreen(app));
        }
        display.setCurrent(ui);
        app.startWork();
    }

    protected void pauseApp() {
    }

    protected void destroyApp(boolean unconditional) {
        close();
    }

    /* Saves what is unsaved and lets go of the camera and the network. */
    private void close() {
        if (ui != null) {
            flow.saveEdit();
            ui.close();
            app.shutdown();
            ui = null;
        }
    }

    private static TransportFactory sockets() {
        return new TransportFactory() {
            public Transport newTransport() {
                return new MidpSocketTransport();
            }
        };
    }

    private static App create() {
        Entropy entropy = new Entropy();
        CertificateCache certificates = new CertificateCache();
        final TlsDialer dialer = new TlsDialer(sockets(), entropy,
                new PinnedVerifier(certificates), STALL_TIMEOUT);
        App app = new App(entropy, certificates, dialer, deviceKey());
        app.uploader.setIdleWork(new Runnable() {
            public void run() {
                dialer.prepare();
            }
        });
        app.load();
        return app;
    }

    private static String deviceKey() {
        String imei = System.getProperty("com.sonyericsson.imei");
        return imei == null ? "" : imei;
    }
}
