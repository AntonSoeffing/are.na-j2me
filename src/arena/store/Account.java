package arena.store;

import arena.tls.SHA256;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * The access token and whose it is.
 *
 * The stored form hides the token from a casual look at the phone's files, no
 * more: the salt is stored beside it and the device key is a value any program
 * on the phone may be able to read. What protects the token is that RMS is
 * private to this app.
 */
public final class Account {
    private static final int VERSION = 1;
    private static final int SALT_BYTES = 32;
    private static final int CHECK_BYTES = 8;
    private static final int MIN_TOKEN = 16;
    private static final int MAX_TOKEN = 256;

    public final String token;
    /** 0 until the server has told us. */
    public final long userId;
    public final String userName;

    public Account(String token, long userId, String userName) {
        this.token = token;
        this.userId = userId;
        this.userName = userName;
    }

    /**
     * The token held in a token file: the file's text without a byte order mark
     * or surrounding white space. Null unless that is a plausible token, which
     * also keeps anything that could break a request header out.
     */
    public static String parseToken(byte[] file) {
        int from = 0;
        int to = file.length;
        if (to >= 3 && file[0] == (byte) 0xef && file[1] == (byte) 0xbb && file[2] == (byte) 0xbf) {
            from = 3;
        }
        while (from < to && isSpace(file[from])) {
            from++;
        }
        while (to > from && isSpace(file[to - 1])) {
            to--;
        }
        if (to - from < MIN_TOKEN || to - from > MAX_TOKEN) {
            return null;
        }
        StringBuffer token = new StringBuffer();
        for (int i = from; i < to; i++) {
            if (file[i] < '!' || file[i] > '~') {
                return null;
            }
            token.append((char) file[i]);
        }
        return token.toString();
    }

    /**
     * @param salt      32 random bytes
     * @param deviceKey something particular to this phone; may be empty
     */
    public byte[] encode(byte[] salt, String deviceKey) throws IOException {
        byte[] secret = token.getBytes();
        byte[] check = check(salt, secret);
        crypt(secret, salt, deviceKey);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(VERSION);
        out.write(salt, 0, SALT_BYTES);
        out.writeShort(secret.length);
        out.write(secret);
        out.write(check, 0, CHECK_BYTES);
        out.writeLong(userId);
        out.writeUTF(userName.length() <= 200 ? userName : userName.substring(0, 200));
        out.close();
        return bytes.toByteArray();
    }

    /** The account from encode(), or null if it is absent or cannot be read back. */
    public static Account decode(byte[] data, String deviceKey) {
        if (data == null) {
            return null;
        }
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
            if (in.readByte() != VERSION) {
                return null;
            }
            byte[] salt = new byte[SALT_BYTES];
            in.readFully(salt);
            int length = in.readUnsignedShort();
            if (length < MIN_TOKEN || length > MAX_TOKEN) {
                return null;
            }
            byte[] secret = new byte[length];
            in.readFully(secret);
            byte[] stored = new byte[CHECK_BYTES];
            in.readFully(stored);
            crypt(secret, salt, deviceKey);
            byte[] expected = check(salt, secret);
            for (int i = 0; i < CHECK_BYTES; i++) {
                if (stored[i] != expected[i]) {
                    return null;
                }
            }
            long userId = in.readLong();
            return new Account(new String(secret), userId, in.readUTF());
        } catch (IOException e) {
            return null;
        }
    }

    /* XORs data with a keystream from the salt and device key. */
    private static void crypt(byte[] data, byte[] salt, String deviceKey) throws IOException {
        byte[] key = deviceKey.getBytes("UTF-8");
        byte[] block = new byte[32];
        SHA256 sha = new SHA256();
        for (int i = 0; i < data.length; i++) {
            if (i % 32 == 0) {
                sha.reset();
                sha.update(salt, 0, SALT_BYTES);
                sha.update(key, 0, key.length);
                sha.update((byte) (i / 32));
                sha.digest(block, 0);
            }
            data[i] ^= block[i % 32];
        }
    }

    /* Tells a wrong device key from the right one. */
    private static byte[] check(byte[] salt, byte[] secret) {
        SHA256 sha = new SHA256();
        sha.update(salt, 0, SALT_BYTES);
        sha.update(secret, 0, secret.length);
        byte[] digest = new byte[32];
        sha.digest(digest, 0);
        return digest;
    }

    private static boolean isSpace(byte b) {
        return b == ' ' || b == '\n' || b == '\r' || b == '\t' || b == 0;
    }
}
