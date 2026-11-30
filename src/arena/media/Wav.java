package arena.media;

/**
 * A recording in a WAV file. For keeping and sending, 16-bit sound is halved to
 * mu-law (G.711), which Are.na takes and browsers play; for playing on the
 * phone it is turned back into what the recorder made.
 */
public final class Wav {
    private static final int PCM = 1;
    private static final int MULAW = 7;
    private static final int BIAS = 0x84;
    private static final int CLIP = 32635;

    private final int format;
    public final int channels;
    /** Samples a second. */
    public final int rate;
    /** Bits a sample. */
    public final int bits;
    private final int offset;
    private final int length;

    private Wav(int format, int channels, int rate, int bits, int offset, int length) {
        this.format = format;
        this.channels = channels;
        this.rate = rate;
        this.bits = bits;
        this.offset = offset;
        this.length = length;
    }

    /** @return null if this is not a WAV file with sound in it */
    public static Wav parse(byte[] file) {
        if (file.length < 12 || !tag(file, 0, "RIFF") || !tag(file, 8, "WAVE")) {
            return null;
        }
        int format = 0;
        int channels = 0;
        int rate = 0;
        int bits = 0;
        int at = 12;
        while (at <= file.length - 8) {
            int size = int32(file, at + 4);
            int body = at + 8;
            int left = file.length - body;
            if (tag(file, at, "data")) {
                // A recorder that could not go back to fill in the length leaves it wrong.
                int length = size <= 0 || size > left ? left : size;
                if (channels <= 0 || rate <= 0 || bits <= 0 || length == 0) {
                    return null;
                }
                return new Wav(format, channels, rate, bits, body, length);
            }
            if (size < 0 || size > left) {
                return null;
            }
            if (tag(file, at, "fmt ") && size >= 16) {
                format = int16(file, body);
                channels = int16(file, body + 2);
                rate = int32(file, body + 4);
                bits = int16(file, body + 14);
            }
            // Chunks start on even positions.
            at = body + size + (size & 1);
        }
        return null;
    }

    /** How long it plays. */
    public int millis() {
        int second = rate * channels * ((bits + 7) / 8);
        return second > 0 ? (int) (length * 1000L / second) : 0;
    }

    /** The same sound at half the size, or the file itself if it is not 16-bit PCM. */
    public static byte[] compress(byte[] file) {
        Wav wav = parse(file);
        if (wav == null || wav.format != PCM || wav.bits != 16) {
            return file;
        }
        int samples = wav.length / 2;
        // Formats other than PCM have an extension size and a "fact" chunk.
        int header = 58;
        byte[] out = new byte[header + samples + (samples & 1)];
        riff(out, MULAW, wav.channels, wav.rate, wav.channels, 8, 18);
        put(out, 38, "fact");
        int32(out, 42, 4);
        int32(out, 46, samples / wav.channels);
        put(out, 50, "data");
        int32(out, 54, samples);
        for (int i = 0; i < samples; i++) {
            int at = wav.offset + 2 * i;
            out[header + i] = encode((short) int16(file, at));
        }
        return out;
    }

    /** A mu-law file as 16-bit PCM again; any other file as it is. */
    public static byte[] expand(byte[] file) {
        Wav wav = parse(file);
        if (wav == null || wav.format != MULAW || wav.bits != 8) {
            return file;
        }
        int header = 44;
        byte[] out = new byte[header + 2 * wav.length];
        riff(out, PCM, wav.channels, wav.rate, 2 * wav.channels, 16, 16);
        put(out, 36, "data");
        int32(out, 40, 2 * wav.length);
        for (int i = 0; i < wav.length; i++) {
            int16(out, header + 2 * i, decode(file[wav.offset + i]));
        }
        return out;
    }

    static byte encode(int sample) {
        int sign = 0;
        if (sample < 0) {
            sign = 0x80;
            sample = -sample;
        }
        sample = Math.min(sample, CLIP) + BIAS;
        int exponent = 7;
        for (int bit = 0x4000; (sample & bit) == 0 && exponent > 0; bit >>= 1) {
            exponent--;
        }
        int mantissa = (sample >> (exponent + 3)) & 15;
        return (byte) ~(sign | exponent << 4 | mantissa);
    }

    static int decode(byte code) {
        int c = ~code & 255;
        int sample = ((((c & 15) << 3) + BIAS) << ((c >> 4) & 7)) - BIAS;
        return (c & 0x80) != 0 ? -sample : sample;
    }

    /* The file header up to the end of the "fmt " chunk. */
    private static void riff(byte[] out, int format, int channels, int rate, int frame,
            int bits, int formatSize) {
        put(out, 0, "RIFF");
        int32(out, 4, out.length - 8);
        put(out, 8, "WAVE");
        put(out, 12, "fmt ");
        int32(out, 16, formatSize);
        int16(out, 20, format);
        int16(out, 22, channels);
        int32(out, 24, rate);
        int32(out, 28, rate * frame);
        int16(out, 32, frame);
        int16(out, 34, bits);
    }

    private static boolean tag(byte[] b, int at, String name) {
        for (int i = 0; i < 4; i++) {
            if (b[at + i] != (byte) name.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    private static void put(byte[] b, int at, String name) {
        for (int i = 0; i < 4; i++) {
            b[at + i] = (byte) name.charAt(i);
        }
    }

    private static int int16(byte[] b, int at) {
        return (b[at] & 255) | (b[at + 1] & 255) << 8;
    }

    private static int int32(byte[] b, int at) {
        return int16(b, at) | int16(b, at + 2) << 16;
    }

    private static void int16(byte[] b, int at, int value) {
        b[at] = (byte) value;
        b[at + 1] = (byte) (value >> 8);
    }

    private static void int32(byte[] b, int at, int value) {
        int16(b, at, value);
        int16(b, at + 2, value >> 16);
    }
}
