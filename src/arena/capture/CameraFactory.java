package arena.capture;

/** Makes a new, unopened Camera for each use. */
public interface CameraFactory {
    Camera newCamera();
}
