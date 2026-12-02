package arena.app;

import arena.capture.Camera;
import arena.capture.CameraFactory;
import arena.store.Item;
import arena.ui.Keys;
import arena.ui.Screen;
import arena.ui.Text;
import arena.ui.Theme;
import java.util.Timer;
import java.util.TimerTask;
import javax.microedition.lcdui.Graphics;

/**
 * The viewfinder. The camera runs only while this screen is on top, and stops
 * once nothing has been done with it for a while, as it drains the battery.
 * Everything done with it happens on other threads, one at a time.
 */
final class CameraScreen extends Screen {
    private static final int CLOSED = 0;
    private static final int OPENING = 1;
    private static final int READY = 2;
    private static final int TAKING = 3;
    private static final int FAILED = 4;

    private static final String PAUSED =
            "The camera is off to save the battery. Press the centre key to start it.";

    /* One thing at a time may use the camera, also across screens. */
    private static final Object HARDWARE = new Object();

    private final Flow flow;
    private final CameraFactory cameras;
    /* The running camera; a new one for each time it is started. */
    private Camera camera;
    private int state = CLOSED;
    /* The screen is on top, so the camera should run. */
    private boolean wanted;
    private String message;
    /* Stops the camera when it has run unused for too long, or null. */
    private Timer unused;

    CameraScreen(Flow flow, CameraFactory cameras) {
        this.flow = flow;
        this.cameras = cameras;
    }

    public String title() {
        return "Camera";
    }

    protected String badge() {
        return flow.app.sendBadge();
    }

    protected synchronized String leftLabel() {
        // The viewfinder covers the content, so what happens now is said down here.
        return state == READY ? "Shoot" : state == TAKING ? "Taking picture..."
                : state == FAILED ? "Retry" : state == CLOSED && message == PAUSED ? "Start" : null;
    }

    protected synchronized void paint(Graphics g, int width, int height) {
        g.setColor(0x000000);
        g.fillRect(0, 0, width, height);
        String text = message;
        if (state == OPENING) {
            text = "Starting the camera...";
        }
        if (text != null) {
            g.setColor(0xffffff);
            g.setFont(Theme.SMALL);
            Text.paragraph(g, text, Theme.MARGIN, Theme.MARGIN, width - 2 * Theme.MARGIN);
        }
    }

    protected void shown() {
        synchronized (this) {
            wanted = true;
            if (state != CLOSED) {
                return;
            }
        }
        open();
    }

    protected void covered() {
        synchronized (this) {
            // A permission question covers the screen while the camera is busy.
            if (state != READY) {
                return;
            }
        }
        release();
    }

    protected void left() {
        synchronized (this) {
            wanted = false;
        }
        release();
    }

    protected boolean key(int key) {
        if (key != Keys.SELECT && key != Keys.CAMERA && key != Keys.SOFT_LEFT) {
            return false;
        }
        int now;
        synchronized (this) {
            now = state;
        }
        if (now == READY) {
            take();
        } else if (now == FAILED || now == CLOSED) {
            synchronized (this) {
                state = CLOSED;
                wanted = true;
            }
            open();
        }
        return true;
    }

    private void open() {
        synchronized (this) {
            if (state != CLOSED) {
                return;
            }
            state = OPENING;
            message = null;
        }
        new Thread() {
            public void run() {
                synchronized (HARDWARE) {
                    synchronized (CameraScreen.this) {
                        if (!wanted) {
                            state = CLOSED;
                            return;
                        }
                    }
                    Camera fresh = null;
                    String failure = null;
                    try {
                        // A large picture needs much memory for a moment. Freed
                        // now, so that the shot itself is not held up.
                        flow.makeRoom();
                        fresh = cameras.newCamera();
                        fresh.open(flow.ui, 0, flow.ui.contentTop(), flow.ui.getWidth(),
                                flow.ui.contentHeight());
                    } catch (SecurityException e) {
                        failure = "Using the camera was not allowed";
                    } catch (Throwable e) {
                        failure = "The camera did not start: " + e;
                    }
                    boolean close;
                    synchronized (CameraScreen.this) {
                        close = failure != null || !wanted;
                        state = failure != null ? FAILED : close ? CLOSED : READY;
                        camera = close ? null : fresh;
                        message = failure;
                        if (!close) {
                            watch();
                        }
                    }
                    if (close && fresh != null) {
                        fresh.close();
                    }
                }
                flow.ui.repaint();
            }
        }.start();
    }

    private void take() {
        synchronized (this) {
            if (state != READY) {
                return;
            }
            state = TAKING;
            message = null;
        }
        flow.ui.repaint();
        new Thread() {
            public void run() {
                Item item = null;
                String failure = null;
                synchronized (HARDWARE) {
                    Camera running;
                    synchronized (CameraScreen.this) {
                        running = camera;
                    }
                    try {
                        // Gone if the screen was left in the meantime.
                        if (running != null) {
                            byte[] jpeg = running.snapshot(flow.app.photoWidth(),
                                    flow.app.photoHeight());
                            // Saved at once: the app can be closed without warning.
                            item = flow.app.addPhoto(jpeg);
                        }
                    } catch (SecurityException e) {
                        failure = "Taking pictures was not allowed";
                    } catch (OutOfMemoryError e) {
                        failure = "Not enough memory. Choose a smaller photo size.";
                    } catch (Throwable e) {
                        failure = "No picture: " + e.getMessage();
                    }
                }
                boolean stayed;
                synchronized (CameraScreen.this) {
                    // Closed in the meantime if the screen was left.
                    if (state == TAKING) {
                        state = READY;
                        watch();
                    }
                    message = failure;
                    stayed = wanted;
                }
                if (item != null && stayed) {
                    flow.taken(CameraScreen.this, item);
                }
                flow.ui.repaint();
            }
        }.start();
    }

    private void release() {
        final Camera old;
        synchronized (this) {
            // While opening, the thread doing it looks at wanted afterwards.
            if (state == OPENING) {
                return;
            }
            state = CLOSED;
            old = camera;
            camera = null;
            unwatch();
        }
        if (old != null) {
            new Thread() {
                public void run() {
                    synchronized (HARDWARE) {
                        old.close();
                    }
                }
            }.start();
        }
    }

    /* Counts from now how long the camera is unused. Call while synchronized. */
    private void watch() {
        unwatch();
        final Timer timer = new Timer();
        unused = timer;
        timer.schedule(new TimerTask() {
            public void run() {
                pause(timer);
            }
        }, flow.idleLimit());
    }

    /* Call while synchronized. */
    private void unwatch() {
        if (unused != null) {
            unused.cancel();
            unused = null;
        }
    }

    private void pause(Timer timer) {
        synchronized (this) {
            // Not if a picture is being taken, or the count began again.
            if (unused != timer || state != READY) {
                return;
            }
            release();
            message = PAUSED;
        }
        flow.ui.repaint();
    }
}
