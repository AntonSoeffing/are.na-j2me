package arena.files;

import arena.media.FileNames;

/** One picture or video file on the phone. */
public final class Picture {
    public final String url;
    public final String name;
    /** When last changed, in System.currentTimeMillis() time. */
    public final long modified;
    public final int size;
    public final boolean video;
    /** Quarters clockwise the user has turned it, for this visit of the gallery. */
    public int turn;

    Picture(String url, String name, long modified, int size) {
        this.url = url;
        this.name = name;
        this.modified = modified;
        this.size = size;
        video = FileNames.videoType(name) != null;
    }
}
