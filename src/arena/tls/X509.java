package arena.tls;

import java.io.IOException;

/**
 * The few parts of an X.509 certificate that PinnedVerifier needs. Only
 * RSA keys and SHA-256 with RSA signatures are accepted.
 */
final class X509 {
    private static final String SHA256_WITH_RSA = "2a864886f70d01010b";
    private static final String RSA_ENCRYPTION = "2a864886f70d010101";
    private static final String SUBJECT_ALT_NAME = "551d11";

    byte[] der;
    /* The signed part (tbsCertificate) within der. */
    int signedOffset;
    int signedLength;
    byte[] signature;
    long notBefore;
    long notAfter;
    byte[] modulus;
    byte[] exponent;

    private int issuerOffset;
    private int issuerLength;
    private int namesOffset;
    private int namesLength;

    static X509 parse(byte[] der) throws IOException {
        try {
            X509 c = new X509();
            c.read(der);
            return c;
        } catch (RuntimeException e) {
            throw new ServerCheckException("Unreadable certificate");
        }
    }

    boolean issuedBy(byte[] subject) {
        if (subject.length != issuerLength) {
            return false;
        }
        for (int i = 0; i < issuerLength; i++) {
            if (der[issuerOffset + i] != subject[i]) {
                return false;
            }
        }
        return true;
    }

    /** Matches the dNSName entries of subjectAltName; "*" covers one label. */
    boolean matchesHost(String host) throws IOException {
        String wanted = host.toLowerCase();
        int dot = wanted.indexOf('.');
        Der names = new Der(der, namesOffset, namesLength);
        while (names.more()) {
            names.read();
            if (names.tag != 0x82) {
                continue;
            }
            StringBuffer s = new StringBuffer();
            for (int i = 0; i < names.length; i++) {
                s.append((char) (der[names.offset + i] & 255));
            }
            String name = s.toString().toLowerCase();
            if (name.equals(wanted)) {
                return true;
            }
            if (name.startsWith("*.") && name.indexOf('.', 2) > 0 && dot > 0
                    && wanted.substring(dot).equals(name.substring(1))) {
                return true;
            }
        }
        return false;
    }

    private void read(byte[] bytes) throws IOException {
        der = bytes;
        Der certificate = new Der(bytes, 0, bytes.length).enter(0x30);

        certificate.expect(0x30);
        signedOffset = certificate.start;
        signedLength = certificate.position - certificate.start;
        Der signed = new Der(bytes, certificate.offset, certificate.length);

        Der algorithm = certificate.enter(0x30);
        algorithm.expect(0x06);
        if (!algorithm.is(SHA256_WITH_RSA)) {
            throw new ServerCheckException("Certificate is not signed with RSA and SHA-256");
        }
        certificate.expect(0x03);
        signature = certificate.copy(1);

        signed.read();
        if (signed.tag == 0xA0) {
            signed.read(); // version, then the serial number
        }
        signed.expect(0x30); // signature algorithm again
        signed.expect(0x30);
        issuerOffset = signed.start;
        issuerLength = signed.position - signed.start;

        Der validity = signed.enter(0x30);
        notBefore = time(validity);
        notAfter = time(validity);

        signed.expect(0x30); // subject

        Der publicKey = signed.enter(0x30);
        Der keyType = publicKey.enter(0x30);
        keyType.expect(0x06);
        if (!keyType.is(RSA_ENCRYPTION)) {
            throw new ServerCheckException("Certificate key is not RSA");
        }
        publicKey.expect(0x03);
        Der rsa = new Der(bytes, publicKey.offset + 1, publicKey.length - 1).enter(0x30);
        modulus = integer(rsa);
        exponent = integer(rsa);

        while (signed.more()) {
            signed.read();
            if (signed.tag == 0xA3) {
                extensions(new Der(bytes, signed.offset, signed.length).enter(0x30));
            }
        }
    }

    private void extensions(Der list) throws IOException {
        while (list.more()) {
            Der extension = list.enter(0x30);
            extension.expect(0x06);
            boolean altName = extension.is(SUBJECT_ALT_NAME);
            extension.read();
            if (extension.tag == 0x01) {
                extension.read(); // the "critical" flag
            }
            if (altName) {
                Der names = new Der(der, extension.offset, extension.length).enter(0x30);
                namesOffset = names.position;
                namesLength = names.end - names.position;
            }
        }
    }

    private static byte[] integer(Der from) throws IOException {
        from.expect(0x02);
        int skip = 0;
        while (skip < from.length - 1 && from.bytes[from.offset + skip] == 0) {
            skip++;
        }
        return from.copy(skip);
    }

    /* UTCTime or GeneralizedTime, always in UTC, to milliseconds since 1970. */
    private static long time(Der from) throws IOException {
        from.read();
        int p = from.offset;
        int year;
        if (from.tag == 0x17 && from.length == 13) {
            year = two(from.bytes, p);
            year += year < 50 ? 2000 : 1900;
            p += 2;
        } else if (from.tag == 0x18 && from.length == 15) {
            year = two(from.bytes, p) * 100 + two(from.bytes, p + 2);
            p += 4;
        } else {
            throw new ServerCheckException("Unreadable certificate date");
        }
        int month = two(from.bytes, p);
        int day = two(from.bytes, p + 2);
        long seconds = two(from.bytes, p + 4) * 3600
                + two(from.bytes, p + 6) * 60 + two(from.bytes, p + 8);

        // Days since 1970-01-01, counting years from March.
        int y = month <= 2 ? year - 1 : year;
        int era = y / 400;
        int yearOfEra = y - era * 400;
        int dayOfYear = (153 * ((month + 9) % 12) + 2) / 5 + day - 1;
        long days = era * 146097L + yearOfEra * 365 + yearOfEra / 4
                - yearOfEra / 100 + dayOfYear - 719468;
        return (days * 86400 + seconds) * 1000;
    }

    private static int two(byte[] b, int p) throws IOException {
        int tens = b[p] - '0';
        int ones = b[p + 1] - '0';
        if (tens < 0 || tens > 9 || ones < 0 || ones > 9) {
            throw new ServerCheckException("Unreadable certificate date");
        }
        return tens * 10 + ones;
    }

    /** Walks the DER elements in one range of a byte array. */
    private static final class Der {
        final byte[] bytes;
        final int end;
        int position;
        /* The element last read: where it starts, its tag and its contents. */
        int start;
        int tag;
        int offset;
        int length;

        Der(byte[] bytes, int from, int count) throws IOException {
            if (from < 0 || count < 0 || count > bytes.length - from) {
                throw new ServerCheckException("Unreadable certificate");
            }
            this.bytes = bytes;
            position = from;
            end = from + count;
        }

        boolean more() {
            return position < end;
        }

        void read() throws IOException {
            if (end - position < 2) {
                throw new ServerCheckException("Certificate cut short");
            }
            start = position;
            tag = bytes[position++] & 255;
            int n = bytes[position++] & 255;
            if (n >= 128) {
                int count = n & 127;
                if (count < 1 || count > 3 || end - position < count) {
                    throw new ServerCheckException("Unreadable certificate length");
                }
                n = 0;
                while (count-- > 0) {
                    n = (n << 8) | (bytes[position++] & 255);
                }
            }
            if (n > end - position) {
                throw new ServerCheckException("Certificate cut short");
            }
            offset = position;
            length = n;
            position += n;
        }

        void expect(int wanted) throws IOException {
            read();
            if (tag != wanted) {
                throw new ServerCheckException("Unexpected certificate layout");
            }
        }

        Der enter(int wanted) throws IOException {
            expect(wanted);
            return new Der(bytes, offset, length);
        }

        byte[] copy(int skip) throws IOException {
            if (skip > length) {
                throw new ServerCheckException("Unreadable certificate");
            }
            byte[] out = new byte[length - skip];
            System.arraycopy(bytes, offset + skip, out, 0, out.length);
            return out;
        }

        /** Whether the current contents equal the given hex bytes. */
        boolean is(String hex) {
            if (hex.length() != length * 2) {
                return false;
            }
            for (int i = 0; i < length; i++) {
                int expected = (Character.digit(hex.charAt(2 * i), 16) << 4)
                        | Character.digit(hex.charAt(2 * i + 1), 16);
                if ((bytes[offset + i] & 255) != expected) {
                    return false;
                }
            }
            return true;
        }
    }
}
