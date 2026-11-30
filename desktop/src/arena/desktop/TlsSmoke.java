package arena.desktop;

import arena.tls.PinnedVerifier;
import arena.tls.RandomSource;
import arena.tls.TinyTLS;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * Runs the phone's TLS code against the real servers. No token, no writes.
 * Exit code 1 if anything fails.
 */
public final class TlsSmoke {
    private static boolean failed;

    private static final RandomSource RANDOM = new RandomSource() {
        private final SecureRandom secure = new SecureRandom();

        public void nextBytes(byte[] out, int off, int len) {
            byte[] b = new byte[len];
            secure.nextBytes(b);
            System.arraycopy(b, 0, out, off, len);
        }
    };

    public static void main(String[] args) throws Exception {
        // Two requests on one session: keep-alive, and a request spanning several records.
        run("api.are.na", new String[] {"/v3/ping", "/v3/ping"}, new int[] {0, 3000});
        // A large body spread over many incoming records.
        run("api.are.na", new String[] {"/v3/openapi.json"}, new int[] {0});
        run("s3.amazonaws.com", new String[] {"/"}, new int[] {0});
        run("images.are.na", new String[] {"/"}, new int[] {0});
        if (failed) {
            System.exit(1);
        }
    }

    private static void run(String host, String[] paths, int[] padding) {
        StringBuffer log = new StringBuffer();
        TinyTLS tls = new TinyTLS(new JavaSocketTransport(), RANDOM,
                new PinnedVerifier(), log);
        try {
            long start = System.currentTimeMillis();
            tls.connect(host, 443);
            System.out.println(host + ": handshake ok in " + (System.currentTimeMillis() - start) + " ms");
            InputStream in = tls.openInputStream();
            OutputStream out = tls.openOutputStream();
            for (int i = 0; i < paths.length; i++) {
                StringBuilder request = new StringBuilder();
                request.append("GET ").append(paths[i]).append(" HTTP/1.1\r\n")
                        .append("Host: ").append(host).append("\r\n")
                        .append("User-Agent: ArenaJ2ME/0.1\r\n");
                if (padding[i] > 0) {
                    request.append("X-Padding: ");
                    for (int n = 0; n < padding[i]; n++) {
                        request.append('a');
                    }
                    request.append("\r\n");
                }
                request.append("\r\n");
                out.write(request.toString().getBytes("US-ASCII"));
                out.flush();
                response(in, paths[i]);
            }
        } catch (Exception e) {
            failed = true;
            System.out.println(host + ": FAILED " + e);
            System.out.print(log);
        } finally {
            tls.close();
        }
    }

    private static void response(InputStream in, String path) throws Exception {
        String status = line(in);
        int length = -1;
        for (String header = line(in); header.length() > 0; header = line(in)) {
            if (header.toLowerCase().startsWith("content-length:")) {
                length = Integer.parseInt(header.substring(15).trim());
            }
        }
        if (length < 0) {
            throw new IOException("no Content-Length for " + path + " (" + status + ")");
        }
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[2048];
        int left = length;
        while (left > 0) {
            int n = in.read(buffer, 0, Math.min(left, buffer.length));
            if (n < 0) {
                throw new IOException("body cut short, " + left + " bytes missing");
            }
            digest.update(buffer, 0, n);
            left -= n;
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) {
            hex.append(String.format("%02x", b & 255));
        }
        System.out.println("  GET " + path + " -> " + status + ", " + length + " bytes, sha256 " + hex);
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int c = in.read(); c != '\n'; c = in.read()) {
            if (c < 0) {
                throw new IOException("connection closed in headers");
            }
            if (c != '\r') {
                bytes.write(c);
            }
        }
        return bytes.toString("US-ASCII");
    }
}
