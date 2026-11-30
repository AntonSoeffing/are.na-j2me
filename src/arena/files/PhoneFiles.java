package arena.files;

import arena.net.RequestBody;
import arena.sync.Files;
import java.io.IOException;
import java.io.InputStream;
import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;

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
