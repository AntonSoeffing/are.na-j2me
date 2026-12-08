package arena.media;

/** What a file's name says about it. */
public final class FileNames {
    private FileNames() {
    }

    /** The type Are.na is told for a picture file, or null if it is not one. */
    public static String pictureType(String name) {
        String lower = name.toLowerCase();
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") ? "image/jpeg"
                : lower.endsWith(".png") ? "image/png"
                : lower.endsWith(".gif") ? "image/gif" : null;
    }

    /** The type Are.na is told for a video file, or null if it is not one. */
    public static String videoType(String name) {
        String lower = name.toLowerCase();
        // Are.na refuses video/3gpp, but takes a 3GP file, which is built like an MP4, as one.
        return lower.endsWith(".3gp") || lower.endsWith(".mp4") ? "video/mp4" : null;
    }

    /** The type of a picture or video file, or null if it is neither. */
    public static String type(String name) {
        String picture = pictureType(name);
        return picture != null ? picture : videoType(name);
    }

    /** The part of a file URL after the last slash. */
    public static String last(String url) {
        return url.substring(url.lastIndexOf('/') + 1);
    }
}
