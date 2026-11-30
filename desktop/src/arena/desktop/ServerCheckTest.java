package arena.desktop;

import arena.tls.CertificateCache;
import arena.tls.PinnedVerifier;
import arena.tls.RandomSource;
import arena.tls.RsaVerify;
import arena.tls.ServerCheckException;
import arena.tls.TinyTLS;
import arena.tls.Transport;
import arena.tls.VerifiedCache;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.file.Files;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Offline checks of the server verification: RSA against the JDK, then whole
 * handshakes against a stand-in server that may be an impostor. The test
 * certificates are made with keytool on every run.
 *
 * usage: ServerCheckTest <empty work directory>
 */
public final class ServerCheckTest {
    private static final String PASSWORD = "testonly";
    private static int checks;
    private static File directory;

    public static void main(String[] args) throws Exception {
        directory = new File(args[0]);
        rsa();
        handshakes();
        System.out.println("server check: " + checks + " checks passed");
    }

    // ---- RSA against the JDK ----

    private static void rsa() throws Exception {
        Random random = new Random(2);
        for (int bits : new int[] {1024, 2047, 2048, 3072, 4096}) {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(bits);
            for (int round = 0; round < 3; round++) {
                KeyPair pair = generator.generateKeyPair();
                RSAPublicKey key = (RSAPublicKey) pair.getPublic();
                byte[] n = unsigned(key.getModulus());
                byte[] e = unsigned(key.getPublicExponent());
                byte[] data = new byte[200];
                random.nextBytes(data);
                byte[] signature = sign(pair.getPrivate(), "SHA256withRSA", data);
                check(RsaVerify.sha256(n, e, signature, data, 0, data.length), "RSA accepts, " + bits);
                check(!RsaVerify.sha256(n, e, signature, data, 0, data.length - 1),
                        "RSA rejects other data, " + bits);
                byte[] bad = signature.clone();
                bad[random.nextInt(bad.length)] ^= 1;
                check(!RsaVerify.sha256(n, e, bad, data, 0, data.length), "RSA rejects bad signature, " + bits);
                check(!RsaVerify.sha256(n, e, sign(pair.getPrivate(), "SHA1withRSA", data),
                        data, 0, data.length), "RSA rejects SHA-1, " + bits);
                BigInteger above = new BigInteger(1, signature).add(key.getModulus());
                if (above.bitLength() <= n.length * 8) {
                    check(!RsaVerify.sha256(n, e, fixed(above, n.length), data, 0, data.length),
                            "RSA rejects a signature above the modulus, " + bits);
                }
            }
        }
    }

    // ---- handshakes ----

    private static final class Identity {
        byte[] certificate;
        PrivateKey key;
    }

    private static void handshakes() throws Exception {
        authority("ca", "CN=Test CA");
        authority("impostor", "CN=Test CA");
        authority("stranger", "CN=Another CA");
        Identity good = leaf("good", "ca", "dns:api.are.na", "-1d", 30);
        Identity wild = leaf("wild", "ca", "dns:*.are.na", "-1d", 30);
        Identity expired = leaf("expired", "ca", "dns:api.are.na", "-40d", 10);
        Identity early = leaf("early", "ca", "dns:api.are.na", "+10d", 10);
        Identity forged = leaf("forged", "impostor", "dns:api.are.na", "-1d", 30);
        Identity unknown = leaf("unknown", "stranger", "dns:api.are.na", "-1d", 30);

        String[][] pins = {pin("ca")};
        String host = "api.are.na";

        accepted(pins, host, new FakeServer(good));
        accepted(pins, host, new FakeServer(wild));
        accepted(pins, "API.ARE.NA", new FakeServer(good));

        rejected(pins, "s3.amazonaws.com", new FakeServer(good), "not for");
        rejected(pins, "a.b.are.na", new FakeServer(wild), "not for");
        rejected(pins, "are.na", new FakeServer(wild), "not for");
        rejected(pins, host, new FakeServer(expired), "date");
        rejected(pins, host, new FakeServer(early), "date");
        rejected(pins, host, new FakeServer(unknown), "not trusted");
        rejected(pins, host, new FakeServer(forged), "signature is wrong");
        rejected(new String[0][], host, new FakeServer(good), "not trusted");
        rejected(new PinnedVerifier(), host, new FakeServer(good), "not trusted");

        FakeServer server = new FakeServer(good);
        server.signingKey = forged.key;
        rejected(pins, host, server, "did not sign");

        server = new FakeServer(good);
        server.swapKey = true;
        rejected(pins, host, server, "did not sign");

        server = new FakeServer(good);
        server.replayOldRandom = true;
        rejected(pins, host, server, "did not sign");

        // A changed serial number breaks the issuer's signature.
        Identity altered = new Identity();
        altered.key = good.key;
        altered.certificate = good.certificate.clone();
        altered.certificate[16] ^= 1;
        rejected(pins, host, new FakeServer(altered), "signature is wrong");

        server = new FakeServer(good);
        server.omitKeyExchange = true;
        failsBeforeKeys(pins, host, server, "Missing ServerKeyExchange");

        server = new FakeServer(good);
        server.omitCertificate = true;
        failsBeforeKeys(pins, host, server, "Unexpected ServerKeyExchange");

        cached(pins, host, good, expired, forged);

        // Damaged certificates must never crash the parser, and may only pass if
        // the signed part is untouched (damage to the unsigned wrapper around
        // it, in fields we do not read, changes nothing).
        int signedEnd = 4 + ((X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(good.certificate)))
                .getTBSCertificate().length;
        Random random = new Random(3);
        for (int i = 0; i < 3000; i++) {
            Identity damaged = new Identity();
            damaged.key = good.key;
            damaged.certificate = i % 3 == 0
                    ? Arrays.copyOf(good.certificate, 1 + random.nextInt(good.certificate.length - 1))
                    : good.certificate.clone();
            if (i % 3 != 0) {
                for (int n = 0; n <= random.nextInt(4); n++) {
                    int at = random.nextInt(damaged.certificate.length);
                    damaged.certificate[at] ^= 1 + random.nextInt(255);
                }
            }
            if (Arrays.equals(damaged.certificate, good.certificate)) {
                continue;
            }
            byte[] signed = new byte[100];
            byte[] signature = sign(good.key, "SHA256withRSA", signed);
            try {
                new PinnedVerifier(pins).verify(host, damaged.certificate, signed, signature);
                check(damaged.certificate.length >= signedEnd && Arrays.equals(
                        Arrays.copyOfRange(damaged.certificate, 4, signedEnd),
                        Arrays.copyOfRange(good.certificate, 4, signedEnd)),
                        "certificate with changed contents accepted, case " + i);
            } catch (ServerCheckException expected) {
                checks++;
            }
        }
    }

    /**
     * A remembered certificate skips the issuer's signature and nothing else.
     */
    private static void cached(String[][] pins, String host, Identity good, Identity expired,
            Identity forged) throws Exception {
        RecordingCache cache = new RecordingCache();
        PinnedVerifier verifier = new PinnedVerifier(pins, cache);

        accepted(verifier, host, new FakeServer(good));
        check(cache.hits == 0 && cache.adds == 1, "first use is checked and remembered");
        accepted(verifier, host, new FakeServer(good));
        check(cache.hits == 1 && cache.adds == 1, "second use comes from the cache");

        rejected(verifier, "s3.amazonaws.com", new FakeServer(good), "not for");
        FakeServer server = new FakeServer(good);
        server.signingKey = forged.key;
        rejected(verifier, host, server, "did not sign");
        server = new FakeServer(good);
        server.replayOldRandom = true;
        rejected(verifier, host, server, "did not sign");

        rejected(verifier, host, new FakeServer(forged), "signature is wrong");
        rejected(verifier, host, new FakeServer(forged), "signature is wrong");
        check(cache.adds == 1, "a refused signature is not remembered");

        // The same names but another key, or no issuer at all: the entry is void.
        String[][] replaced = {pin("impostor")};
        rejected(new PinnedVerifier(replaced, cache), host, new FakeServer(good), "signature is wrong");
        rejected(new PinnedVerifier(new String[0][], cache), host, new FakeServer(good), "not trusted");

        // An entry for an expired certificate does not let it back in.
        cache.everything = true;
        rejected(verifier, host, new FakeServer(expired), "date");
        cache.everything = false;

        // Stored and restored, the entry still counts.
        CertificateCache copy = new CertificateCache();
        check(cache.inner.isChanged(), "a new entry marks the cache changed");
        copy.restore(cache.inner.save());
        check(!cache.inner.isChanged(), "saving clears the mark");
        RecordingCache restored = new RecordingCache();
        restored.inner = copy;
        accepted(new PinnedVerifier(pins, restored), host, new FakeServer(good));
        check(restored.hits == 1 && restored.adds == 0, "entry survives storage");

        // Only the most recently used are kept.
        CertificateCache small = new CertificateCache();
        for (int i = 0; i < 8; i++) {
            small.add(filled(i));
        }
        check(small.contains(filled(0)), "oldest entry still there");
        small.add(filled(8));
        check(small.contains(filled(0)) && !small.contains(filled(1)) && small.contains(filled(8)),
                "least recently used entry is dropped");
        byte[] saved = small.save();
        for (byte[] bad : new byte[][] {null, {}, {2}, Arrays.copyOf(saved, saved.length - 1),
                Arrays.copyOf(saved, saved.length + 32 * 2)}) {
            small.restore(bad);
            check(!small.contains(filled(8)), "damaged cache is empty");
        }
    }

    private static byte[] filled(int value) {
        byte[] b = new byte[32];
        Arrays.fill(b, (byte) value);
        return b;
    }

    private static final class RecordingCache implements VerifiedCache {
        CertificateCache inner = new CertificateCache();
        boolean everything;
        int hits;
        int adds;

        public boolean contains(byte[] fingerprint) {
            boolean found = everything || inner.contains(fingerprint);
            if (found) {
                hits++;
            }
            return found;
        }

        public void add(byte[] fingerprint) {
            adds++;
            inner.add(fingerprint);
        }
    }

    private static void accepted(PinnedVerifier verifier, String host, FakeServer server) {
        IOException result = connect(verifier, host, server);
        check(!(result instanceof ServerCheckException)
                && "Unexpected EOF".equals(result.getMessage())
                && server.sentMoreThanHello(), "accepts " + host + ", got " + result);
    }

    private static void accepted(String[][] pins, String host, FakeServer server) {
        IOException result = connect(new PinnedVerifier(pins), host, server);
        // The stand-in stops after its first messages, so a client that accepted
        // it sends its key and then runs out of input.
        check(!(result instanceof ServerCheckException)
                && "Unexpected EOF".equals(result.getMessage())
                && server.sentMoreThanHello(), "accepts " + host + ", got " + result);
    }

    private static void rejected(String[][] pins, String host, FakeServer server, String reason) {
        rejected(new PinnedVerifier(pins), host, server, reason);
    }

    private static void rejected(PinnedVerifier verifier, String host, FakeServer server, String reason) {
        IOException result = connect(verifier, host, server);
        check(result instanceof ServerCheckException && result.getMessage().contains(reason)
                && !server.sentMoreThanHello(), "rejects (" + reason + "), got " + result);
    }

    private static void failsBeforeKeys(String[][] pins, String host, FakeServer server, String reason) {
        IOException result = connect(new PinnedVerifier(pins), host, server);
        check(result.getMessage().contains(reason) && !server.sentMoreThanHello(),
                "fails (" + reason + "), got " + result);
    }

    private static IOException connect(PinnedVerifier verifier, String host, FakeServer server) {
        RandomSource random = new RandomSource() {
            private final Random r = new Random(4);

            public void nextBytes(byte[] out, int off, int len) {
                for (int i = 0; i < len; i++) {
                    out[off + i] = (byte) r.nextInt();
                }
            }
        };
        try {
            new TinyTLS(server, random, verifier, null).connect(host, 443);
            throw new AssertionError("the stand-in server cannot finish a handshake");
        } catch (IOException e) {
            return e;
        }
    }

    /** Answers a ClientHello with ServerHello .. ServerHelloDone, then nothing. */
    private static final class FakeServer implements Transport {
        private final Identity identity;
        private final ByteArrayOutputStream received = new ByteArrayOutputStream();
        PrivateKey signingKey;
        boolean swapKey;
        boolean replayOldRandom;
        boolean omitKeyExchange;
        boolean omitCertificate;
        private int helloLength;

        FakeServer(Identity identity) {
            this.identity = identity;
            signingKey = identity.key;
        }

        boolean sentMoreThanHello() {
            return received.size() > helloLength;
        }

        public void open(String host, int port) {
        }

        public OutputStream openOutputStream() {
            return received;
        }

        public InputStream openInputStream() {
            return new InputStream() {
                private InputStream flight;

                public int read() throws IOException {
                    return flight().read();
                }

                public int read(byte[] b, int off, int len) throws IOException {
                    return flight().read(b, off, len);
                }

                private InputStream flight() throws IOException {
                    if (flight == null) {
                        try {
                            flight = new ByteArrayInputStream(answer());
                        } catch (Exception e) {
                            throw new AssertionError(e);
                        }
                    }
                    return flight;
                }
            };
        }

        public void close() {
        }

        private byte[] answer() throws Exception {
            byte[] hello = received.toByteArray();
            helloLength = hello.length;
            byte[] clientRandom = Arrays.copyOfRange(hello, 11, 43);
            if (replayOldRandom) {
                clientRandom[0] ^= 1;
            }
            byte[] serverRandom = new byte[32];
            Arrays.fill(serverRandom, (byte) 7);

            List<byte[]> messages = new ArrayList<byte[]>();
            messages.add(message(2, join(new byte[] {3, 3}, serverRandom,
                    new byte[] {0, (byte) 0xC0, 0x2F, 0})));
            if (!omitCertificate) {
                byte[] entry = join(length(identity.certificate.length), identity.certificate);
                messages.add(message(11, join(length(entry.length), entry)));
            }
            if (!omitKeyExchange) {
                byte[] publicKey = new byte[32];
                publicKey[0] = 9;
                byte[] params = join(new byte[] {3, 0, 29, 32}, publicKey);
                byte[] signature = sign(signingKey, "SHA256withRSA",
                        join(clientRandom, serverRandom, params));
                if (swapKey) {
                    params[4] = 11; // a different public key under the same signature
                }
                messages.add(message(12, join(params,
                        new byte[] {4, 1, (byte) (signature.length >> 8), (byte) signature.length},
                        signature)));
            }
            messages.add(message(14, new byte[0]));
            byte[] body = join(messages.toArray(new byte[0][]));
            return join(new byte[] {22, 3, 3, (byte) (body.length >> 8), (byte) body.length}, body);
        }
    }

    // ---- test certificates ----

    private static void authority(String name, String subject) throws Exception {
        keytool(name, "-genkeypair", "-alias", "key", "-dname", subject, "-keyalg", "RSA",
                "-keysize", "2048", "-sigalg", "SHA256withRSA", "-validity", "90",
                "-startdate", "-45d", "-ext", "bc:c=ca:true");
    }

    private static Identity leaf(String name, String issuer, String san, String start, int days)
            throws Exception {
        keytool(name, "-genkeypair", "-alias", "key", "-dname", "CN=" + name, "-keyalg", "RSA",
                "-keysize", "2048", "-validity", "90");
        String request = new File(directory, name + ".csr").getPath();
        String result = new File(directory, name + ".der").getPath();
        keytool(name, "-certreq", "-alias", "key", "-file", request);
        keytool(issuer, "-gencert", "-alias", "key", "-infile", request, "-outfile", result,
                "-sigalg", "SHA256withRSA", "-startdate", start, "-validity", String.valueOf(days),
                "-ext", "san=" + san);
        Identity identity = new Identity();
        identity.certificate = Files.readAllBytes(new File(result).toPath());
        identity.key = (PrivateKey) store(name).getKey("key", PASSWORD.toCharArray());
        return identity;
    }

    private static String[] pin(String name) throws Exception {
        X509Certificate certificate = (X509Certificate) store(name).getCertificate("key");
        RSAPublicKey key = (RSAPublicKey) certificate.getPublicKey();
        return new String[] {name, hex(certificate.getSubjectX500Principal().getEncoded()),
                hex(unsigned(key.getModulus())), hex(unsigned(key.getPublicExponent()))};
    }

    private static KeyStore store(String name) throws Exception {
        KeyStore store = KeyStore.getInstance("JKS");
        store.load(Files.newInputStream(new File(directory, name + ".jks").toPath()),
                PASSWORD.toCharArray());
        return store;
    }

    private static void keytool(String store, String... arguments) throws Exception {
        List<String> command = new ArrayList<String>();
        command.add(new File(System.getProperty("java.home"), "bin/keytool").getPath());
        command.addAll(Arrays.asList(arguments));
        command.addAll(Arrays.asList("-keystore", new File(directory, store + ".jks").getPath(),
                "-storetype", "JKS", "-storepass", PASSWORD, "-keypass", PASSWORD));
        File log = new File(directory, "keytool.log");
        Process process = new ProcessBuilder(command).redirectErrorStream(true)
                .redirectOutput(log).start();
        if (process.waitFor() != 0) {
            throw new IOException("keytool failed: " + new String(Files.readAllBytes(log.toPath())));
        }
    }

    // ---- helpers ----

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
        checks++;
    }

    private static byte[] sign(PrivateKey key, String algorithm, byte[] data) throws Exception {
        Signature signature = Signature.getInstance(algorithm);
        signature.initSign(key);
        signature.update(data);
        return signature.sign();
    }

    private static byte[] unsigned(BigInteger value) {
        byte[] b = value.toByteArray();
        return b[0] == 0 ? Arrays.copyOfRange(b, 1, b.length) : b;
    }

    private static byte[] fixed(BigInteger value, int size) {
        byte[] b = unsigned(value);
        byte[] out = new byte[size];
        System.arraycopy(b, 0, out, size - b.length, b.length);
        return out;
    }

    private static byte[] message(int type, byte[] body) {
        return join(new byte[] {(byte) type}, length(body.length), body);
    }

    private static byte[] length(int n) {
        return new byte[] {(byte) (n >> 16), (byte) (n >> 8), (byte) n};
    }

    private static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.write(part, 0, part.length);
        }
        return out.toByteArray();
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) {
            s.append(String.format("%02x", x & 255));
        }
        return s.toString();
    }
}
