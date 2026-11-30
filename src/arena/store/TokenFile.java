package arena.store;

import java.io.IOException;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.Vector;
import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;
import javax.microedition.io.file.FileSystemRegistry;

/**
 * The token file the user copies onto the phone, read through JSR-75. File
 * access can put up a permission prompt, so do not call this on the UI thread.
 */
public final class TokenFile {
    public static final String NAME = "arena-token.txt";
    private static final int MAX_BYTES = 1024;

    public final String url;
    public final byte[] contents;

    private TokenFile(String url, byte[] contents) {
        this.url = url;
        this.contents = contents;
    }

    /**
     * Looks in the "other" folder and the top folder of each drive.
     *
     * @return the first such file, or null if there is none
     * @throws SecurityException if none was found and some place was refused
     */
    public static TokenFile find() throws IOException {
        if (System.getProperty("microedition.io.file.FileConnection.version") == null) {
            throw new IOException("This phone gives apps no file access");
        }
        Vector roots = new Vector();
        for (Enumeration e = FileSystemRegistry.listRoots(); e.hasMoreElements();) {
            roots.addElement(e.nextElement());
        }
        String[] folders = {"other/", ""};
        SecurityException refused = null;
        IOException failed = null;
        for (int i = 0; i < roots.size(); i++) {
            for (int j = 0; j < folders.length; j++) {
                String url = "file:///" + roots.elementAt(i) + folders[j] + NAME;
                try {
                    TokenFile file = read(url);
                    if (file != null) {
                        return file;
                    }
                } catch (SecurityException e) {
                    refused = e;
                } catch (IOException e) {
                    failed = e;
                }
            }
        }
        if (refused != null) {
            throw refused;
        }
        if (failed != null) {
            throw failed;
        }
        return null;
    }

    public static void delete(String url) throws IOException {
        FileConnection file = (FileConnection) Connector.open(url, Connector.READ_WRITE);
        try {
            file.delete();
        } finally {
            file.close();
        }
    }

    /* Null if there is no file there; an error only for a file that is. */
    private static TokenFile read(String url) throws IOException {
        FileConnection file = null;
        boolean present = false;
        try {
            file = (FileConnection) Connector.open(url, Connector.READ);
            present = file.exists() && !file.isDirectory();
        } catch (IOException e) {
            // A drive that cannot be looked at, such as an empty card slot.
        } finally {
            if (file != null && !present) {
                file.close();
            }
        }
        if (!present) {
            return null;
        }
        try {
            long size = file.fileSize();
            if (size < 0 || size > MAX_BYTES) {
                throw new IOException(NAME + " is too large");
            }
            byte[] contents = new byte[(int) size];
            InputStream in = file.openInputStream();
            try {
                int done = 0;
                while (done < contents.length) {
                    int n = in.read(contents, done, contents.length - done);
                    if (n < 0) {
                        throw new IOException(NAME + " could not be read");
                    }
                    done += n;
                }
            } finally {
                in.close();
            }
            return new TokenFile(url, contents);
        } finally {
            file.close();
        }
    }
}
