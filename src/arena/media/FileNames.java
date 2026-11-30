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

    /** The part of a file URL after the last slash. */
    public static String last(String url) {
        return url.substring(url.lastIndexOf('/') + 1);
    }
}
