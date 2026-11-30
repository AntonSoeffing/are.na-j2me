package arena.tls;

/**
 * RSA PKCS#1 v1.5 signature verification with SHA-256, without BigInteger.
 * Montgomery multiplication on 28-bit limbs, so that a limb product plus
 * carries fits in a long. Handles public values only, so it need not run in
 * constant time.
 */
public final class RsaVerify {
    private static final int BITS = 28;
    private static final int MASK = (1 << BITS) - 1;
    private static final int MAX_BYTES = 512;

    /* DER prefix of DigestInfo for SHA-256. */
    private static final byte[] DIGEST_INFO = {
        0x30, 0x31, 0x30, 0x0d, 0x06, 0x09, 0x60, (byte) 0x86, 0x48, 0x01,
        0x65, 0x03, 0x04, 0x02, 0x01, 0x05, 0x00, 0x04, 0x20
    };

    private final int[] n;
    private final int[] work;
    private final int inverse;

    private RsaVerify(int[] n) {
        this.n = n;
        work = new int[n.length + 1];
        // Newton's iteration for 1/n[0] mod 2^32; each step doubles the correct bits.
        int x = n[0];
        for (int i = 0; i < 4; i++) {
            x *= 2 - n[0] * x;
        }
        inverse = -x & MASK;
    }

    /**
     * @param modulus  big-endian, without leading zeros
     * @param exponent big-endian, at most three bytes
     */
    public static boolean sha256(byte[] modulus, byte[] exponent, byte[] signature,
            byte[] data, int off, int len) {
        int size = modulus.length;
        if (size < 64 || size > MAX_BYTES || signature.length != size
                || exponent.length < 1 || exponent.length > 3
                || (modulus[size - 1] & 1) == 0 || modulus[0] == 0) {
            return false;
        }
        int e = 0;
        for (int i = 0; i < exponent.length; i++) {
            e = (e << 8) | (exponent[i] & 255);
        }
        if (e < 3 || (e & 1) == 0) {
            return false;
        }
        int top = 8;
        while ((modulus[0] & 255) >> (top - 1) == 0) {
            top--;
        }
        int bits = (size - 1) * 8 + top;
        int limbs = (bits + BITS - 1) / BITS;
        int[] n = limbs(modulus, limbs);
        int[] s = limbs(signature, limbs);
        if (!less(s, n)) {
            return false;
        }
        byte[] recovered = new RsaVerify(n).power(s, e, bits, size);

        // Build the one valid encoding and compare all of it.
        byte[] expected = new byte[size];
        int hashAt = size - 32;
        int infoAt = hashAt - DIGEST_INFO.length;
        expected[1] = 1;
        for (int i = 2; i < infoAt - 1; i++) {
            expected[i] = (byte) 0xff;
        }
        System.arraycopy(DIGEST_INFO, 0, expected, infoAt, DIGEST_INFO.length);
        SHA256 sha = new SHA256();
        sha.update(data, off, len);
        sha.digest(expected, hashAt);

        for (int i = 0; i < size; i++) {
            if (recovered[i] != expected[i]) {
                return false;
            }
        }
        return true;
    }

    /* s^e mod n, as size big-endian bytes. */
    private byte[] power(int[] s, int e, int bits, int size) {
        int limbs = n.length;
        int rBits = limbs * BITS;

        // R mod n, where R = 2^rBits: start below n and double up to R.
        int[] one = new int[limbs];
        one[(bits - 1) / BITS] = 1 << ((bits - 1) % BITS);
        for (int i = bits - 1; i < rBits; i++) {
            doubleMod(one);
        }
        // The Montgomery form of 2 raised to rBits is R * R mod n.
        int[] two = copy(one);
        doubleMod(two);
        int[] square = copy(one);
        for (int bit = 30; bit >= 0; bit--) {
            multiply(square, square, square);
            if ((rBits >>> bit & 1) != 0) {
                multiply(square, two, square);
            }
        }

        int[] base = new int[limbs];
        multiply(s, square, base);
        int[] result = copy(base);
        int highest = 23;
        while ((e >>> highest & 1) == 0) {
            highest--;
        }
        for (int bit = highest - 1; bit >= 0; bit--) {
            multiply(result, result, result);
            if ((e >>> bit & 1) != 0) {
                multiply(result, base, result);
            }
        }
        int[] plainOne = new int[limbs];
        plainOne[0] = 1;
        multiply(result, plainOne, result);

        byte[] out = new byte[size];
        for (int i = 0; i < size; i++) {
            int bit = i * 8;
            int limb = bit / BITS;
            int shift = bit % BITS;
            int v = result[limb] >>> shift;
            if (shift > BITS - 8 && limb + 1 < limbs) {
                v |= result[limb + 1] << (BITS - shift);
            }
            out[size - 1 - i] = (byte) v;
        }
        return out;
    }

    /* out = a * b / R mod n. out may be a or b. */
    private void multiply(int[] a, int[] b, int[] out) {
        int[] m = n;
        int[] t = work;
        int limbs = m.length;
        for (int i = 0; i <= limbs; i++) {
            t[i] = 0;
        }
        for (int i = 0; i < limbs; i++) {
            long ai = a[i];
            long c = t[0] + ai * b[0];
            long q = (((int) c & MASK) * inverse) & MASK;
            c = (c + q * m[0]) >>> BITS;
            for (int j = 1; j < limbs; j++) {
                c += t[j] + ai * b[j] + q * m[j];
                t[j - 1] = (int) c & MASK;
                c >>>= BITS;
            }
            c += t[limbs];
            t[limbs - 1] = (int) c & MASK;
            t[limbs] = (int) (c >>> BITS);
        }
        if (t[limbs] != 0 || !less(t, m)) {
            subtract(t, m);
        }
        System.arraycopy(t, 0, out, 0, limbs);
    }

    private void doubleMod(int[] x) {
        int carry = 0;
        for (int i = 0; i < x.length; i++) {
            int v = (x[i] << 1) | carry;
            x[i] = v & MASK;
            carry = v >>> BITS;
        }
        if (carry != 0 || !less(x, n)) {
            subtract(x, n);
        }
    }

    /* Compares the low n.length limbs of a with n. */
    private static boolean less(int[] a, int[] n) {
        for (int i = n.length - 1; i >= 0; i--) {
            if (a[i] != n[i]) {
                return a[i] < n[i];
            }
        }
        return false;
    }

    private static void subtract(int[] x, int[] n) {
        int borrow = 0;
        for (int i = 0; i < n.length; i++) {
            int v = x[i] - n[i] - borrow;
            borrow = v >>> 31;
            x[i] = v & MASK;
        }
    }

    private static int[] limbs(byte[] bigEndian, int count) {
        int[] out = new int[count];
        for (int i = 0; i < bigEndian.length; i++) {
            int value = bigEndian[bigEndian.length - 1 - i] & 255;
            int bit = i * 8;
            int limb = bit / BITS;
            int shift = bit % BITS;
            if (limb < count) {
                out[limb] |= (value << shift) & MASK;
                if (shift > BITS - 8 && limb + 1 < count) {
                    out[limb + 1] |= value >>> (BITS - shift);
                }
            }
        }
        return out;
    }

    private static int[] copy(int[] x) {
        int[] out = new int[x.length];
        System.arraycopy(x, 0, out, 0, x.length);
        return out;
    }
}
