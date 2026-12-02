package arena.emutest;

import arena.capture.Camera;
import arena.capture.CameraFactory;
import javax.microedition.lcdui.Canvas;

/** A camera that always sees the same picture. */
final class FakeCamera implements CameraFactory {
    volatile int opened;
    volatile int closed;
    volatile int width;
    volatile boolean refuse;
    /* What the camera sees, if not the test picture. */
    volatile byte[] photo;

    public Camera newCamera() {
        return new Camera() {
            private boolean running;

            public void open(Canvas canvas, int x, int y, int w, int h) {
                if (refuse) {
                    throw new SecurityException();
                }
                running = true;
                opened++;
            }

            public byte[] snapshot(int w, int h) {
                width = w;
                return photo != null ? photo : FakeAreNa.unhex(Fixtures.PHOTO_JPEG_HEX);
            }

            public void close() {
                if (running) {
                    running = false;
                    closed++;
                }
            }
        };
    }
}
