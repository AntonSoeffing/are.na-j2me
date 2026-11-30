package arena.tls;

public final class GCM {

    private final AES128 aes = new AES128();
    private final long[] tableHigh = new long[16];
    private final long[] tableLow = new long[16];

    private final byte[] H = new byte[16];
    private final byte[] S = new byte[16];
    private final byte[] counter = new byte[16];
    private final byte[] stream = new byte[16];
    private final byte[] block = new byte[16];
    private final byte[] j0 = new byte[16];

    public void setKey(byte[] key, int off) {
        aes.setKey(key, off);

        int i;

        for (i = 0; i < 16; i++) {
            block[i] = 0;
        }

        aes.encryptBlock(block, 0, H, 0);
        buildTable();
    }

    public void encrypt(
            byte[] nonce,
            int nonceOff,
            byte[] aad,
            int aadOff,
            int aadLen,
            byte[] data,
            int dataOff,
            int dataLen,
            byte[] tag,
            int tagOff) {

        makeJ0(nonce, nonceOff);

        /*
         * First encryption counter is inc32(J0).
         */
        inc32(counter);

        int p = dataOff;
        int remaining = dataLen;

        while (remaining > 0) {
            aes.encryptBlock(
                counter, 0,
                stream, 0
            );

            int n = remaining;

            if (n > 16) {
                n = 16;
            }

            int i;

            for (i = 0; i < n; i++) {
                data[p + i] ^=
                    stream[i];
            }

            p += n;
            remaining -= n;

            inc32(counter);
        }

        calculateGHash(
            aad, aadOff, aadLen,
            data, dataOff, dataLen
        );

        aes.encryptBlock(
            j0, 0,
            stream, 0
        );

        int i;

        for (i = 0; i < 16; i++) {
            tag[tagOff + i] =
                (byte)(stream[i] ^ S[i]);
        }
    }

    public boolean decrypt(
            byte[] nonce,
            int nonceOff,
            byte[] aad,
            int aadOff,
            int aadLen,
            byte[] data,
            int dataOff,
            int dataLen,
            byte[] tag,
            int tagOff) {

        makeJ0(nonce, nonceOff);

        /*
         * GHASH authenticates ciphertext, so this must
         * happen BEFORE decrypting data in place.
         */
        calculateGHash(
            aad, aadOff, aadLen,
            data, dataOff, dataLen
        );
        
        aes.encryptBlock(
            j0, 0,
            stream, 0
        );

        int diff = 0;
        int i;

        for (i = 0; i < 16; i++) {
            diff |=
                (stream[i] ^ S[i] ^ tag[tagOff + i])
                & 255;
        }

        if (diff != 0) {
            return false;
        }

        inc32(counter);

        int p = dataOff;
        int remaining = dataLen;

        while (remaining > 0) {
            aes.encryptBlock(
                counter, 0,
                stream, 0
            );

            int n = remaining;

            if (n > 16) {
                n = 16;
            }

            for (i = 0; i < n; i++) {
                data[p + i] ^=
                    stream[i];
            }

            p += n;
            remaining -= n;

            inc32(counter);
        }

        return true;
    }

    /*
     * For a 96-bit nonce:
     *
     * J0 = nonce || 0x00000001
     */
    private void makeJ0(
            byte[] nonce,
            int off) {

        int i;

        for (i = 0; i < 12; i++) {
            j0[i] = nonce[off + i];
        }

        j0[12] = 0;
        j0[13] = 0;
        j0[14] = 0;
        j0[15] = 1;

        System.arraycopy(
            j0,
            0,
            counter,
            0,
            16
        );
    }

    private void calculateGHash(
            byte[] aad,
            int aadOff,
            int aadLen,
            byte[] cipher,
            int cipherOff,
            int cipherLen) {

        int i;

        for (i = 0; i < 16; i++) {
            S[i] = 0;
        }

        ghashData(
            aad,
            aadOff,
            aadLen
        );

        ghashData(
            cipher,
            cipherOff,
            cipherLen
        );

        /*
         * Final block:
         *
         * [64-bit AAD bit length]
         * [64-bit ciphertext bit length]
         */
        for (i = 0; i < 16; i++) {
            block[i] = 0;
        }

        putLength(
            block,
            0,
            ((long)aadLen) << 3
        );

        putLength(
            block,
            8,
            ((long)cipherLen) << 3
        );

        xorBlock(S, block);
        multiplyH(S);
    }

    private void ghashData(
            byte[] data,
            int off,
            int len) {

        while (len > 0) {
            int n = len;

            if (n > 16) {
                n = 16;
            }

            int i;

            for (i = 0; i < 16; i++) {
                block[i] = 0;
            }

            for (i = 0; i < n; i++) {
                block[i] = data[off + i];
            }

            xorBlock(S, block);
            multiplyH(S);

            off += n;
            len -= n;
        }
    }

    /*
     * GF(2^128) multiply, x = x * H, four bits at a time
     * (Shoup's table method). Allocates nothing.
     */
    private void multiplyH(byte[] x) {
        int n = x[15] & 15;
        long zh = tableHigh[n];
        long zl = tableLow[n];
        int i;
        for (i = 15; i >= 0; i--) {
            int low = x[i] & 15;
            int high = (x[i] >>> 4) & 15;
            if (i != 15) {
                n = (int) zl & 15;
                zl = (zh << 60) | (zl >>> 4);
                zh = (zh >>> 4) ^ ((long) REDUCE[n] << 48) ^ tableHigh[low];
                zl ^= tableLow[low];
            }
            n = (int) zl & 15;
            zl = (zh << 60) | (zl >>> 4);
            zh = (zh >>> 4) ^ ((long) REDUCE[n] << 48) ^ tableHigh[high];
            zl ^= tableLow[high];
        }
        for (i = 7; i >= 0; i--) {
            x[i] = (byte) zh;
            x[i + 8] = (byte) zl;
            zh >>>= 8;
            zl >>>= 8;
        }
    }

    /* Fills the table with the 16 multiples of H. */
    private void buildTable() {
        long vh = 0;
        long vl = 0;
        int i;
        for (i = 0; i < 8; i++) {
            vh = (vh << 8) | (H[i] & 255);
            vl = (vl << 8) | (H[i + 8] & 255);
        }
        tableHigh[0] = 0;
        tableLow[0] = 0;
        tableHigh[8] = vh;
        tableLow[8] = vl;
        for (i = 4; i > 0; i >>= 1) {
            long carry = (vl & 1) * 0xE100000000000000L;
            vl = (vh << 63) | (vl >>> 1);
            vh = (vh >>> 1) ^ carry;
            tableHigh[i] = vh;
            tableLow[i] = vl;
        }
        for (i = 2; i <= 8; i <<= 1) {
            int j;
            for (j = 1; j < i; j++) {
                tableHigh[i + j] = tableHigh[i] ^ tableHigh[j];
                tableLow[i + j] = tableLow[i] ^ tableLow[j];
            }
        }
    }

    private static final int[] REDUCE = {
        0x0000, 0x1c20, 0x3840, 0x2460, 0x7080, 0x6ca0, 0x48c0, 0x54e0,
        0xe100, 0xfd20, 0xd940, 0xc560, 0x9180, 0x8da0, 0xa9c0, 0xb5e0
    };

    private static void xorBlock(
            byte[] x,
            byte[] y) {

        int i;

        for (i = 0; i < 16; i++) {
            x[i] ^= y[i];
        }
    }

    private static void inc32(byte[] x) {
        int i;

        for (i = 15; i >= 12; i--) {
            x[i]++;

            if (x[i] != 0) {
                break;
            }
        }
    }

    private static void putLength(
            byte[] out,
            int off,
            long value) {

        int i;

        for (i = 7; i >= 0; i--) {
            out[off + i] =
                (byte)value;

            value >>>= 8;
        }
    }
}