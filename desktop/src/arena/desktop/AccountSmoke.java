package arena.desktop;

import arena.api.ArenaApi;
import arena.api.Channel;
import arena.api.User;
import arena.net.Dialer;
import arena.net.HttpClient;
import arena.net.Link;
import arena.net.TlsDialer;
import arena.net.TransportFactory;
import arena.store.Account;
import arena.store.ChannelList;
import arena.sync.ChannelSync;
import arena.tls.CertificateCache;
import arena.tls.PinnedVerifier;
import arena.tls.RandomSource;
import arena.tls.Transport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.SecureRandom;

/**
 * Fetches the real account's channel list with the phone's code. Reads only.
 * Prints counts, sizes and times, never the token, names or titles.
 *
 * usage: AccountSmoke <token file>
 */
public final class AccountSmoke {
    private static int dials;

    public static void main(String[] args) throws Exception {
        String token = Account.parseToken(Files.readAllBytes(Paths.get(args[0])));
        if (token == null) {
            throw new IOException("no token in " + args[0]);
        }
        RandomSource random = new RandomSource() {
            private final SecureRandom secure = new SecureRandom();

            public void nextBytes(byte[] out, int off, int len) {
                byte[] b = new byte[len];
                secure.nextBytes(b);
                System.arraycopy(b, 0, out, off, len);
            }
        };
        CertificateCache certificates = new CertificateCache();
        final Dialer tls = new TlsDialer(new TransportFactory() {
            public Transport newTransport() {
                return new JavaSocketTransport();
            }
        }, random, new PinnedVerifier(certificates), 30000);
        Dialer counted = new Dialer() {
            public Link dial(String host, int port) throws IOException {
                dials++;
                return tls.dial(host, port);
            }
        };

        // Two rounds: the second connects with the certificate already known.
        for (int round = 1; round <= 2; round++) {
            HttpClient http = new HttpClient(ArenaApi.HOST, counted, 1000);
            try {
                long start = System.currentTimeMillis();
                ArenaApi api = new ArenaApi(http, token);
                User user = api.me();
                long me = System.currentTimeMillis() - start;
                ChannelList list = ChannelSync.fetch(api, user.id, new ChannelSync.Progress() {
                    public void fetched(int count, int total) {
                        System.out.println("  fetched " + count + " of " + total);
                    }
                });
                long all = System.currentTimeMillis() - start;
                int[] kinds = new int[3];
                int dated = 0;
                int outOfOrder = 0;
                for (int i = 0; i < list.size(); i++) {
                    Channel c = list.get(i);
                    kinds[c.visibility]++;
                    if (c.updated > 0) {
                        dated++;
                    }
                    if (i > 0 && c.updated > list.get(i - 1).updated) {
                        outOfOrder++;
                    }
                }
                if (outOfOrder > 0) {
                    throw new IOException(outOfOrder + " channels out of order");
                }
                System.out.println("round " + round + ": me " + me + " ms, total " + all + " ms, "
                        + list.size() + " channels (open " + kinds[0] + ", closed " + kinds[1]
                        + ", private " + kinds[2] + "), " + dated + " dated, sorted, "
                        + list.encode().length + " bytes stored");
            } finally {
                http.close();
            }
        }
        System.out.println("connections " + dials + ", certificate remembered "
                + certificates.isChanged());
    }
}
