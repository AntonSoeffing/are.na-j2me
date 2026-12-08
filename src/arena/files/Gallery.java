package arena.files;

import arena.media.FileNames;
import java.io.IOException;
import java.util.Enumeration;
import java.util.Vector;
import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;

/**
 * The picture and video files in a few folders and the folders inside them. Listing can
 * put up a permission prompt and takes a while, so do not do it on the UI
 * thread.
 */
public final class Gallery {
    /* How many folders deep below each starting one: DCIM/100MSDCF is one. */
    private static final int DEPTH = 2;

    /** Hears how the search is going. */
    public interface Progress {
        /** @return false to give the search up */
        boolean found(int count);
    }

    private final String[] folders;

    /** @param folders folder URLs, each ending in a slash */
    public Gallery(String[] folders) {
        this.folders = folders;
    }

    /** Where the W910i keeps pictures and videos: its own memory and the memory card. */
    public static String[] phoneFolders() {
        String camera = property("fileconn.dir.photos", "file:///c:/camera/");
        String videos = property("fileconn.dir.videos", "file:///c:/videos/");
        String card = property("fileconn.dir.memorycard", "file:///e:/");
        String[] all = {camera, "file:///c:/pictures/", videos, card + "DCIM/",
            card + "pictures/", card + "videos/"};
        // A folder named twice would show its files twice.
        Vector once = new Vector();
        for (int i = 0; i < all.length; i++) {
            if (!once.contains(all[i])) {
                once.addElement(all[i]);
            }
        }
        String[] folders = new String[once.size()];
        once.copyInto(folders);
        return folders;
    }

    /**
     * @return the pictures and videos, newest first
     * @throws IOException       if this phone gives no file access
     * @throws SecurityException if nothing was found and some place was refused
     */
    public Picture[] pictures(Progress progress) throws IOException {
        if (System.getProperty("microedition.io.file.FileConnection.version") == null) {
            throw new IOException("This phone gives apps no file access");
        }
        Search search = new Search(progress);
        for (int i = 0; i < folders.length; i++) {
            search.look(folders[i], DEPTH);
        }
        if (search.found.isEmpty() && search.refused != null) {
            throw search.refused;
        }
        Picture[] pictures = new Picture[search.found.size()];
        search.found.copyInto(pictures);
        sort(pictures, new Picture[pictures.length], 0, pictures.length);
        return pictures;
    }

    private static String property(String name, String otherwise) {
        String value = System.getProperty(name);
        if (value == null || value.length() == 0) {
            return otherwise;
        }
        return value.endsWith("/") ? value : value + "/";
    }

    /* Merge sort, newest first; equal dates by name, the later one first. */
    private static void sort(Picture[] p, Picture[] spare, int from, int to) {
        if (to - from < 2) {
            return;
        }
        int middle = (from + to) / 2;
        sort(p, spare, from, middle);
        sort(p, spare, middle, to);
        System.arraycopy(p, from, spare, from, to - from);
        int a = from;
        int b = middle;
        for (int i = from; i < to; i++) {
            boolean second = a >= middle || (b < to && newer(spare[b], spare[a]));
            p[i] = second ? spare[b++] : spare[a++];
        }
    }

    private static boolean newer(Picture a, Picture b) {
        return a.modified != b.modified ? a.modified > b.modified : a.name.compareTo(b.name) > 0;
    }

    private static final class Search {
        final Vector found = new Vector();
        SecurityException refused;
        private final Progress progress;
        private boolean stopped;

        Search(Progress progress) {
            this.progress = progress;
        }

        void look(String folder, int depth) {
            // A folder that is not there, or a card that is out, holds nothing.
            Vector names = new Vector();
            FileConnection directory = null;
            try {
                directory = (FileConnection) Connector.open(folder, Connector.READ);
                if (directory.exists() && directory.isDirectory()) {
                    for (Enumeration e = directory.list(); e.hasMoreElements();) {
                        names.addElement(e.nextElement());
                    }
                }
            } catch (SecurityException e) {
                refused = e;
            } catch (IOException ignored) {
            } finally {
                close(directory);
            }
            for (int i = 0; i < names.size() && !stopped; i++) {
                String name = (String) names.elementAt(i);
                if (name.startsWith(".")) {
                    continue;
                }
                if (name.endsWith("/")) {
                    if (depth > 0) {
                        look(folder + name, depth - 1);
                    }
                } else if (FileNames.type(name) != null) {
                    add(folder + name, name);
                }
            }
        }

        private void add(String url, String name) {
            FileConnection file = null;
            try {
                file = (FileConnection) Connector.open(url, Connector.READ);
                long size = file.fileSize();
                if (size > 0 && size <= Integer.MAX_VALUE) {
                    found.addElement(new Picture(url, name, file.lastModified(), (int) size));
                    stopped = !progress.found(found.size());
                }
            } catch (SecurityException e) {
                refused = e;
            } catch (IOException ignored) {
            } finally {
                close(file);
            }
        }

        private static void close(FileConnection file) {
            if (file != null) {
                try {
                    file.close();
                } catch (IOException ignored) {
                }
            }
        }
    }
}
