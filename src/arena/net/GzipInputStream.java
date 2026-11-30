package arena.net;

import java.io.IOException;
import java.io.InputStream;

/**
 * Decompresses one gzip member (RFC 1951 and 1952) as it is read; CLDC has no
 * inflater. The checksum and length are verified when the end is reached. It
 * may read past the end of the member, so give it a stream that ends there.
 */
public final class GzipInputStream extends InputStream {
    private static final int HEADER = 0;
    private static final int BLOCK = 1;
    private static final int STORED = 2;
    private static final int CODED = 3;
    private static final int DONE = 4;

    private static final int WINDOW = 32768;
    private static final int FAST_BITS = 9;

    private static final int[] LENGTH_BASE = {
        3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31,
        35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258
    };
    private static final int[] LENGTH_EXTRA = {
        0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2,
        3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0
    };
    private static final int[] DISTANCE_BASE = {
        1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193,
        257, 385, 513, 769, 1025, 1537, 2049, 3073, 4097, 6145,
        8193, 12289, 16385, 24577
    };
    private static final int[] DISTANCE_EXTRA = {
        0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6,
        7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13
    };
    /* The order in which a dynamic block lists the lengths of its length code. */
    private static final int[] ORDER = {
        16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15
    };

    private static final int[] CRC = crcTable();

    private final InputStream in;
    private final byte[] input = new byte[1024];
    private int inputPosition;
    private int inputLimit;
    private int bits;
    private int bitCount;

    private final byte[] window = new byte[WINDOW];
    private int windowPosition;
    /* How much of the window holds output, up to its full size. */
    private int history;
    private int size;
    private int crc = -1;

    private int state = HEADER;
    private boolean lastBlock;
    private int storedLeft;
    private int copyLength;
    private int copyDistance;

    private final Code literals = new Code(288);
    private final Code distances = new Code(32);

    public GzipInputStream(InputStream in) {
        this.in = in;
    }

    public int read() throws IOException {
        byte[] one = new byte[1];
        return read(one, 0, 1) < 0 ? -1 : one[0] & 255;
    }

    public int read(byte[] out, int off, int len) throws IOException {
        if (len == 0) {
            return 0;
        }
        int p = off;
        int end = off + len;
        int unchecked = off;
        while (p < end && state != DONE) {
            if (copyLength > 0) {
                while (copyLength > 0 && p < end) {
                    byte b = window[(windowPosition - copyDistance) & (WINDOW - 1)];
                    window[windowPosition] = b;
                    windowPosition = (windowPosition + 1) & (WINDOW - 1);
                    out[p++] = b;
                    copyLength--;
                    if (history < WINDOW) {
                        history++;
                    }
                }
            } else if (state == CODED) {
                int symbol = decode(literals);
                if (symbol < 256) {
                    window[windowPosition] = (byte) symbol;
                    windowPosition = (windowPosition + 1) & (WINDOW - 1);
                    out[p++] = (byte) symbol;
                    if (history < WINDOW) {
                        history++;
                    }
                } else if (symbol == 256) {
                    state = BLOCK;
                } else {
                    startCopy(symbol - 257);
                }
            } else if (state == STORED) {
                if (storedLeft == 0) {
                    state = BLOCK;
                } else {
                    byte b = (byte) take(8);
                    window[windowPosition] = b;
                    windowPosition = (windowPosition + 1) & (WINDOW - 1);
                    out[p++] = b;
                    storedLeft--;
                    if (history < WINDOW) {
                        history++;
                    }
                }
            } else if (state == HEADER) {
                header();
                state = BLOCK;
            } else if (lastBlock) {
                check(out, unchecked, p - unchecked);
                unchecked = p;
                trailer();
                state = DONE;
            } else {
                startBlock();
            }
        }
        check(out, unchecked, p - unchecked);
        return p == off ? -1 : p - off;
    }

    public void close() throws IOException {
        in.close();
    }

    private void header() throws IOException {
        if (take(8) != 0x1f || take(8) != 0x8b || take(8) != 8) {
            throw corrupt("Not gzip");
        }
        int flags = take(8);
        if ((flags & 0xe0) != 0) {
            throw corrupt("Unknown gzip flags");
        }
        for (int i = 0; i < 6; i++) {
            take(8); // modification time, extra flags, system
        }
        if ((flags & 4) != 0) {
            int extra = take(16);
            while (extra-- > 0) {
                take(8);
            }
        }
        if ((flags & 8) != 0) {
            while (take(8) != 0) {
                // file name
            }
        }
        if ((flags & 16) != 0) {
            while (take(8) != 0) {
                // comment
            }
        }
        if ((flags & 2) != 0) {
            take(16);
        }
    }

    private void trailer() throws IOException {
        take(bitCount & 7);
        int expectedCrc = take(16) | (take(16) << 16);
        int expectedSize = take(16) | (take(16) << 16);
        if (expectedCrc != ~crc || expectedSize != size) {
            throw corrupt("Bad gzip checksum");
        }
    }

    private void startBlock() throws IOException {
        lastBlock = take(1) == 1;
        int type = take(2);
        if (type == 0) {
            take(bitCount & 7);
            storedLeft = take(16);
            if (take(16) != (storedLeft ^ 0xffff)) {
                throw corrupt("Bad stored block");
            }
            state = STORED;
        } else if (type == 1) {
            fixedCodes();
            state = CODED;
        } else if (type == 2) {
            dynamicCodes();
            state = CODED;
        } else {
            throw corrupt("Bad block type");
        }
    }

    private void fixedCodes() throws IOException {
        byte[] lengths = new byte[288];
        for (int i = 0; i < 288; i++) {
            lengths[i] = (byte) (i < 144 ? 8 : i < 256 ? 9 : i < 280 ? 7 : 8);
        }
        literals.build(lengths, 0, 288);
        for (int i = 0; i < 32; i++) {
            lengths[i] = 5;
        }
        distances.build(lengths, 0, 32);
    }

    private void dynamicCodes() throws IOException {
        int literalCount = take(5) + 257;
        int distanceCount = take(5) + 1;
        int codeCount = take(4) + 4;
        byte[] codeLengths = new byte[19];
        for (int i = 0; i < codeCount; i++) {
            codeLengths[ORDER[i]] = (byte) take(3);
        }
        // The distance code doubles as the code for the lengths until it is built.
        distances.build(codeLengths, 0, 19);

        int total = literalCount + distanceCount;
        byte[] lengths = new byte[total];
        int i = 0;
        while (i < total) {
            int symbol = decode(distances);
            if (symbol < 16) {
                lengths[i++] = (byte) symbol;
                continue;
            }
            byte value = 0;
            int repeat;
            if (symbol == 16) {
                if (i == 0) {
                    throw corrupt("Nothing to repeat");
                }
                value = lengths[i - 1];
                repeat = 3 + take(2);
            } else if (symbol == 17) {
                repeat = 3 + take(3);
            } else {
                repeat = 11 + take(7);
            }
            if (repeat > total - i) {
                throw corrupt("Too many code lengths");
            }
            while (repeat-- > 0) {
                lengths[i++] = value;
            }
        }
        if (lengths[256] == 0) {
            throw corrupt("Block has no end");
        }
        literals.build(lengths, 0, literalCount);
        distances.build(lengths, literalCount, distanceCount);
    }

    private void startCopy(int index) throws IOException {
        if (index >= LENGTH_BASE.length) {
            throw corrupt("Bad length");
        }
        int length = LENGTH_BASE[index] + take(LENGTH_EXTRA[index]);
        int code = decode(distances);
        if (code >= DISTANCE_BASE.length) {
            throw corrupt("Bad distance");
        }
        int distance = DISTANCE_BASE[code] + take(DISTANCE_EXTRA[code]);
        if (distance > history) {
            throw corrupt("Distance too far back");
        }
        copyLength = length;
        copyDistance = distance;
    }

    private int decode(Code code) throws IOException {
        while (bitCount < FAST_BITS) {
            if (!pull()) {
                break;
            }
        }
        int entry = code.fast[bits & ((1 << FAST_BITS) - 1)];
        int length = entry & 15;
        if (length != 0 && length <= bitCount) {
            bits >>>= length;
            bitCount -= length;
            return entry >>> 4;
        }
        // Longer than the table covers: walk the canonical code bit by bit.
        int value = 0;
        int first = 0;
        int index = 0;
        for (int n = 1; n < 16; n++) {
            value |= take(1);
            int count = code.counts[n];
            if (value - first < count) {
                return code.symbols[index + value - first];
            }
            index += count;
            first = (first + count) << 1;
            value <<= 1;
        }
        throw corrupt("Bad code");
    }

    /* Adds one input byte to the bit buffer, if there is one. */
    private boolean pull() throws IOException {
        if (inputPosition == inputLimit) {
            int n = 0;
            while (n == 0) {
                n = in.read(input, 0, input.length);
            }
            if (n < 0) {
                return false;
            }
            inputPosition = 0;
            inputLimit = n;
        }
        bits |= (input[inputPosition++] & 255) << bitCount;
        bitCount += 8;
        return true;
    }

    /* The next n bits, n at most 16. */
    private int take(int n) throws IOException {
        while (bitCount < n) {
            if (!pull()) {
                throw corrupt("Compressed data cut short");
            }
        }
        int value = bits & ((1 << n) - 1);
        bits >>>= n;
        bitCount -= n;
        return value;
    }

    private void check(byte[] data, int off, int len) {
        int c = crc;
        for (int i = off; i < off + len; i++) {
            c = CRC[(c ^ data[i]) & 255] ^ (c >>> 8);
        }
        crc = c;
        size += len;
    }

    private static IOException corrupt(String what) {
        return new IOException(what);
    }

    private static int[] crcTable() {
        int[] table = new int[256];
        for (int i = 0; i < 256; i++) {
            int c = i;
            for (int k = 0; k < 8; k++) {
                c = (c & 1) != 0 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
            }
            table[i] = c;
        }
        return table;
    }

    /** One Huffman code, built from the bit length of each symbol. */
    private static final class Code {
        /* How many codes have each length, and the symbols in code order. */
        final int[] counts = new int[16];
        final int[] symbols;
        /* Indexed by the next bits of input: symbol << 4 | length, or 0. */
        final int[] fast = new int[1 << FAST_BITS];

        Code(int size) {
            symbols = new int[size];
        }

        void build(byte[] lengths, int off, int n) throws IOException {
            if (n > symbols.length) {
                throw corrupt("Too many codes");
            }
            for (int i = 0; i < 16; i++) {
                counts[i] = 0;
            }
            for (int i = 0; i < n; i++) {
                counts[lengths[off + i]]++;
            }
            counts[0] = 0;
            int free = 1;
            for (int i = 1; i < 16; i++) {
                free = (free << 1) - counts[i];
                if (free < 0) {
                    throw corrupt("Over-full code");
                }
            }

            int[] offsets = new int[16];
            int[] next = new int[16];
            int code = 0;
            for (int i = 1; i < 16; i++) {
                offsets[i] = offsets[i - 1] + counts[i - 1];
                code = (code + counts[i - 1]) << 1;
                next[i] = code;
            }
            for (int i = 0; i < fast.length; i++) {
                fast[i] = 0;
            }
            for (int symbol = 0; symbol < n; symbol++) {
                int length = lengths[off + symbol];
                if (length == 0) {
                    continue;
                }
                symbols[offsets[length]++] = symbol;
                int value = next[length]++;
                if (length <= FAST_BITS) {
                    // The stream carries codes most significant bit first.
                    int reversed = 0;
                    for (int i = 0; i < length; i++) {
                        reversed = (reversed << 1) | ((value >>> i) & 1);
                    }
                    for (int i = reversed; i < fast.length; i += 1 << length) {
                        fast[i] = (symbol << 4) | length;
                    }
                }
            }
        }
    }
}
