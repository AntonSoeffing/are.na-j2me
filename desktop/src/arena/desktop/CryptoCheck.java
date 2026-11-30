package arena.desktop;

import arena.store.Entropy;
import arena.tls.GCM;
import arena.tls.SHA256;
import arena.tls.X25519;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Random;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Offline checks of the primitives against the JDK and RFC 7748. */
public final class CryptoCheck {
    private static int checks;

    public static void main(String[] args) throws Exception {
        Random r = new Random(1);
        int[] lengths = {0, 1, 15, 16, 17, 31, 32, 55, 56, 63, 64, 65, 1024, 1500, 16384};

        for (int length : lengths) {
            byte[] data = random(r, length);

            byte[] digest = new byte[32];
            SHA256 sha = new SHA256();
            int half = length / 2;
            sha.update(data, 0, half);
            sha.update(data, half, length - half);
            sha.digest(digest, 0);
            check(Arrays.equals(digest, MessageDigest.getInstance("SHA-256").digest(data)),
                    "SHA-256 length " + length);

            byte[] key = random(r, 16);
            byte[] nonce = random(r, 12);
            byte[] aad = random(r, 13);
            Cipher jdk = Cipher.getInstance("AES/GCM/NoPadding");
            jdk.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            jdk.updateAAD(aad);
            byte[] expected = jdk.doFinal(data);

            GCM gcm = new GCM();
            gcm.setKey(key, 0);
            byte[] buffer = data.clone();
            byte[] tag = new byte[16];
            gcm.encrypt(nonce, 0, aad, 0, 13, buffer, 0, length, tag, 0);
            check(Arrays.equals(buffer, Arrays.copyOf(expected, length))
                    && Arrays.equals(tag, Arrays.copyOfRange(expected, length, length + 16)),
                    "AES-GCM encrypt length " + length);
            check(gcm.decrypt(nonce, 0, aad, 0, 13, buffer, 0, length, tag, 0)
                    && Arrays.equals(buffer, data), "AES-GCM decrypt length " + length);

            byte[] sealed = expected.clone();
            sealed[r.nextInt(sealed.length)] ^= 1;
            check(!gcm.decrypt(nonce, 0, aad, 0, 13, sealed, 0, length, sealed, length),
                    "AES-GCM rejects tampering, length " + length);
        }

        // RFC 7748 section 6.1
        byte[] alicePrivate = hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a");
        byte[] bobPublic = hex("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f");
        byte[] out = new byte[32];
        new X25519().publicFromPrivate(out, 0, alicePrivate, 0);
        check(Arrays.equals(out, hex("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a")),
                "X25519 public key");
        new X25519().scalarMult(out, 0, alicePrivate, 0, bobPublic, 0);
        check(Arrays.equals(out, hex("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742")),
                "X25519 shared secret");

        byte[] a = new byte[80];
        byte[] b = new byte[80];
        Entropy pool = new Entropy();
        pool.nextBytes(a, 0, 80);
        pool.nextBytes(b, 0, 80);
        check(!Arrays.equals(a, b), "Entropy output changes between requests");
        new Entropy().nextBytes(b, 0, 80);
        check(!Arrays.equals(a, b), "Entropy output differs between pools");

        Entropy first = new Entropy();
        check(!first.isReady(), "Entropy is not ready without key presses");
        for (int i = 0; i < Entropy.KEYS_NEEDED; i++) {
            first.keyPressed(i);
            Thread.sleep(2);
        }
        check(first.isReady(), "Entropy is ready after enough key presses");
        byte[] saved = first.save();
        Entropy second = new Entropy();
        second.restore(saved);
        check(second.isReady(), "Entropy readiness survives a restart");
        check(!Arrays.equals(saved, first.save()), "each saved seed is new");
        Entropy third = new Entropy();
        third.restore(new byte[5]);
        check(!third.isReady(), "a damaged seed is ignored");

        System.out.println("crypto: " + checks + " checks passed");
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
        checks++;
    }

    private static byte[] random(Random r, int length) {
        byte[] b = new byte[length];
        r.nextBytes(b);
        return b;
    }

    private static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) {
            b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        }
        return b;
    }
}
