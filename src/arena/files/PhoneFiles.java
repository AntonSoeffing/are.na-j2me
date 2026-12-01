package arena.files;

import arena.net.RequestBody;
import arena.sync.Files;
import java.io.IOException;
import java.io.InputStream;
import java.util.Enumeration;
import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;
import javax.microedition.io.file.FileSystemRegistry;

/**
 * The phone's files, read through JSR-75. File access can put up a permission
 * prompt, so do not call this on the UI thread.
 */
public final class PhoneFiles implements Files {
    public RequestBody body(final String url) throws IOException {
        FileConnection file = (FileConnection) Connector.open(url, Connector.READ);
        final long size;
        try {
            if (!file.exists() || file.isDirectory()) {
                return null;
            }
            size = file.fileSize();
        } finally {
            file.close();
        }
        if (size <= 0 || size > Integer.MAX_VALUE) {
            throw new IOException("The file cannot be read");
        }
        return new RequestBody() {
            public int length() {
                return (int) size;
            }

            public InputStream open() throws IOException {
                return PhoneFiles.open(url);
            }
        };
    }

    /**
     * Bytes free in the phone's own memory, where record stores are too, or -1
     * if that cannot be told.
     */
    public static long free() {
        try {
            FileConnection root = (FileConnection) Connector.open(memory(), Connector.READ);
            try {
                return root.availableSize();
            } finally {
                root.close();
            }
        } catch (IOException e) {
            return -1;
        } catch (RuntimeException e) {
            // Not allowed, or no such root.
            return -1;
        }
    }

    /* The root of the phone's memory: that of the camera's folder, if told. */
    private static String memory() throws IOException {
        String photos = System.getProperty("fileconn.dir.photos");
        if (photos != null && photos.startsWith("file:///")) {
            int slash = photos.indexOf('/', 8);
            if (slash > 0) {
                return photos.substring(0, slash + 1);
            }
        }
        String card = System.getProperty("fileconn.dir.memorycard");
        Enumeration roots = FileSystemRegistry.listRoots();
        while (roots.hasMoreElements()) {
            String url = "file:///" + roots.nextElement();
            if (card == null || !card.equals(url)) {
                return url;
            }
        }
        throw new IOException("No file system");
    }

    /** The contents of a file. Closing the stream closes the file. */
    public static InputStream open(String url) throws IOException {
        final FileConnection file = (FileConnection) Connector.open(url, Connector.READ);
        InputStream opened = null;
        try {
            opened = file.openInputStream();
        } finally {
            if (opened == null) {
                file.close();
            }
        }
        final InputStream in = opened;
        return new InputStream() {
            public int read() throws IOException {
                return in.read();
            }

            public int read(byte[] b, int off, int len) throws IOException {
                return in.read(b, off, len);
            }

            public long skip(long n) throws IOException {
                return in.skip(n);
            }

            public void close() throws IOException {
                try {
                    in.close();
                } finally {
                    file.close();
                }
            }
        };
    }
}
