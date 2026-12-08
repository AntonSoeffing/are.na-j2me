package arena.desktop;

import static arena.desktop.Checks.check;
import static arena.desktop.Checks.equal;

import arena.media.Exif;
import arena.media.FileNames;
import arena.media.JpegTurn;
import arena.media.Wav;
import arena.net.ByteBody;
import arena.net.RequestBody;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Random;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

/** Offline checks of recordings and picture files. */
public final class MediaTest {
    public static void main(String[] args) throws Exception {
        mulaw();
        damagedSound();
        thumbnails();
        orientations();
        turning();
        names();
        System.out.println("media: " + Checks.count + " checks passed");
    }

    private static void mulaw() throws Exception {
        // Every 16-bit sample, written by the Java sound library.
        short[] samples = new short[65536];
        for (int i = 0; i < samples.length; i++) {
            samples[i] = (short) (i - 32768);
        }
        byte[] pcm = pcm(samples, 8000, 1);
        Wav wav = Wav.parse(pcm);
        check(wav != null && wav.rate == 8000 && wav.channels == 1 && wav.millis() == 8192,
                "PCM read");

        byte[] small = Wav.compress(pcm);
        check(small.length == 58 + samples.length, "half the size: " + small.length);
        // The library reads our file as mu-law and turns it back into samples.
        AudioInputStream read = AudioSystem.getAudioInputStream(new ByteArrayInputStream(small));
        equal(AudioFormat.Encoding.ULAW, read.getFormat().getEncoding(), "mu-law to others");
        check(read.getFrameLength() == samples.length
                && read.getFormat().getSampleRate() == 8000, "length and rate");
        AudioFormat linear = new AudioFormat(8000, 16, 1, true, false);
        byte[] theirs = all(AudioSystem.getAudioInputStream(linear, read));

        byte[] back = Wav.expand(small);
        check(back.length == 44 + 2 * samples.length && Wav.parse(back).millis() == 8192,
                "back to PCM");
        check(Arrays.equals(theirs, Arrays.copyOfRange(back, 44, back.length)),
                "decoded as the library does");
        ByteBuffer values = ByteBuffer.wrap(back, 44, back.length - 44)
                .order(ByteOrder.LITTLE_ENDIAN);
        int previous = Integer.MIN_VALUE;
        for (int i = 0; i < samples.length; i++) {
            int value = values.getShort();
            // The step between codes grows with the loudness.
            int allowed = Math.max(Math.abs(samples[i]) / 16, 8) + 8;
            check(Math.abs(value - samples[i]) <= allowed && value >= previous,
                    "sample " + samples[i] + " came back as " + value);
            Checks.count--;
            previous = value;
        }
        Checks.count++;

        // What is not 16-bit PCM is left alone.
        check(Wav.compress(small) == small && Wav.expand(pcm) == pcm, "once only");
        byte[] stereo = pcm(new short[] {1, 2, 3, 4}, 44100, 2);
        Wav two = Wav.parse(Wav.compress(stereo));
        check(two.channels == 2 && two.rate == 44100
                && Wav.parse(Wav.expand(Wav.compress(stereo))).millis() == two.millis(), "stereo");
        byte[] odd = Wav.compress(pcm(new short[] {1, 2, 3}, 8000, 1));
        check(odd.length == 58 + 4 && Wav.expand(odd).length == 44 + 6, "padded to even");
    }

    private static void damagedSound() throws Exception {
        byte[] pcm = pcm(new short[] {100, -100, 200, -200}, 8000, 1);
        // Recorders that stream leave the length of the data unset.
        for (int size : new int[] {0, -1, 100000}) {
            byte[] unset = pcm.clone();
            ByteBuffer.wrap(unset).order(ByteOrder.LITTLE_ENDIAN).putInt(40, size);
            check(Wav.parse(unset) != null && Wav.compress(unset).length == 62,
                    "data length " + size);
        }
        check(Wav.parse(new byte[0]) == null && Wav.parse("#!AMR\n123456789".getBytes()) == null,
                "not WAV");
        check(Wav.parse(Arrays.copyOf(pcm, 44)) == null, "no sound");
        Random random = new Random(31);
        for (int i = 0; i < 20000; i++) {
            byte[] bad = Arrays.copyOf(pcm, random.nextInt(pcm.length + 1));
            for (int j = random.nextInt(4); j > 0 && bad.length > 0; j--) {
                bad[random.nextInt(bad.length)] = (byte) random.nextInt();
            }
            // Nothing may be thrown.
            Wav wav = Wav.parse(bad);
            if (wav != null) {
                wav.millis();
            }
            Wav.expand(Wav.compress(bad));
        }
        check(true, "damaged files");
    }

    private static void thumbnails() throws IOException {
        byte[] small = {(byte) 0xff, (byte) 0xd8, 1, 2, 3, (byte) 0xff, (byte) 0xd9};
        for (ByteOrder order : new ByteOrder[] {ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN}) {
            for (boolean shortValues : new boolean[] {false, true}) {
                byte[] file = jpeg(exif(small, order, shortValues));
                check(Arrays.equals(small, Exif.read(new ByteArrayInputStream(file)).thumbnail),
                        "thumbnail " + order);
            }
        }
        byte[] file = jpeg(exif(small, ByteOrder.LITTLE_ENDIAN, false));
        // Read slowly, with a skip that does nothing, as some file streams do.
        final InputStream whole = new ByteArrayInputStream(file);
        InputStream grudging = new InputStream() {
            public int read() throws IOException {
                return whole.read();
            }

            public int read(byte[] b, int off, int len) throws IOException {
                return whole.read(b, off, Math.min(len, 3));
            }

            public long skip(long n) {
                return 0;
            }
        };
        check(Arrays.equals(small, Exif.read(grudging).thumbnail), "small reads");

        check(Exif.read(new ByteArrayInputStream(jpeg(null))).thumbnail == null, "none");
        check(Exif.read(new ByteArrayInputStream(new byte[] {(byte) 0x89, 'P', 'N', 'G'})).thumbnail
                == null, "not a JPEG");
        check(Exif.read(new ByteArrayInputStream(
                jpeg("http://ns.adobe.com/xap/1.0/\0 and more".getBytes()))).thumbnail == null, "XMP");
        Random random = new Random(32);
        for (int i = 0; i < 50000; i++) {
            byte[] bad = Arrays.copyOf(file, i % 2 == 0 ? file.length
                    : random.nextInt(file.length + 1));
            for (int j = 1 + random.nextInt(4); j > 0 && bad.length > 0; j--) {
                bad[random.nextInt(bad.length)] = (byte) (random.nextBoolean() ? random.nextInt()
                        : random.nextBoolean() ? 255 : 127);
            }
            // Nothing but null or a JPEG, and nothing thrown.
            byte[] found = Exif.read(new ByteArrayInputStream(bad)).thumbnail;
            check(found == null || (found.length >= 4 && found[0] == (byte) 0xff),
                    "damaged picture");
            Checks.count--;
        }
        check(true, "damaged pictures");
    }

    /*
     * Each orientation as a picture: where the stored pixels of a 3 by 2 picture
     * end up when shown. Turning must show the picture turned.
     */
    private static void orientations() {
        String[] stored = {"abc", "def"};
        for (int o = 1; o <= 8; o++) {
            String[] shown = show(stored, o);
            for (int quarters = 0; quarters <= 5; quarters++) {
                int turned = Exif.turned(o, quarters);
                check(Arrays.equals(shown, show(stored, turned)),
                        "orientation " + o + " turned " + quarters);
                shown = clockwise(shown);
            }
        }
        check(Exif.turned(0, 1) == 6 && Exif.turned(9, 0) == 1, "out of range");
    }

    /* What Exif says each orientation looks like. */
    private static String[] show(String[] stored, int orientation) {
        switch (orientation) {
        case 2:
            return mirrored(stored);
        case 3:
            return clockwise(clockwise(stored));
        case 4:
            return clockwise(clockwise(mirrored(stored)));
        case 5:
            return clockwise(clockwise(clockwise(mirrored(stored))));
        case 6:
            return clockwise(stored);
        case 7:
            return clockwise(mirrored(stored));
        case 8:
            return clockwise(clockwise(clockwise(stored)));
        default:
            return stored;
        }
    }

    private static String[] clockwise(String[] rows) {
        String[] out = new String[rows[0].length()];
        for (int x = 0; x < out.length; x++) {
            out[x] = "";
            for (int y = rows.length - 1; y >= 0; y--) {
                out[x] += rows[y].charAt(x);
            }
        }
        return out;
    }

    private static String[] mirrored(String[] rows) {
        String[] out = new String[rows.length];
        for (int y = 0; y < out.length; y++) {
            out[y] = new StringBuilder(rows[y]).reverse().toString();
        }
        return out;
    }

    private static void turning() throws IOException {
        byte[] small = {(byte) 0xff, (byte) 0xd8, 1, 2, 3, (byte) 0xff, (byte) 0xd9};
        byte[][] files = {
            // With an orientation to change, in both byte orders.
            jpeg(exif(small, ByteOrder.LITTLE_ENDIAN, false)),
            jpeg(exif(small, ByteOrder.BIG_ENDIAN, true)),
            // With an Exif segment that says nothing of it.
            jpeg(plainExif(small, ByteOrder.LITTLE_ENDIAN)),
            jpeg(plainExif(small, ByteOrder.BIG_ENDIAN)),
            // With none at all, and with another use of the same kind of segment.
            jpeg(null),
            jpeg("http://ns.adobe.com/xap/1.0/\0 and more".getBytes()),
            {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xda, 0, 2, 9, (byte) 0xff,
                (byte) 0xd9}};
        for (int f = 0; f < files.length; f++) {
            byte[] file = files[f];
            Exif before = Exif.read(new ByteArrayInputStream(file));
            for (int quarters = 1; quarters <= 3; quarters++) {
                RequestBody body = JpegTurn.turned(new ByteBody(file), quarters);
                byte[] out = all(body.open());
                check(out.length == body.length(), "length " + f);
                check(Arrays.equals(out, all(body.open())), "the same again " + f);
                Exif after = Exif.read(new ByteArrayInputStream(out));
                check(after.orientation == Exif.turned(before.orientation, quarters),
                        "file " + f + " turned " + quarters + ": " + after.orientation);
                check(Arrays.equals(before.thumbnail, after.thumbnail), "thumbnail kept " + f);
                // The picture itself is as it was.
                int scan = find(file, 0xda);
                check(Arrays.equals(Arrays.copyOfRange(file, scan, file.length),
                        Arrays.copyOfRange(out, find(out, 0xda), out.length)), "picture " + f);
                // And a turn can be turned on.
                Exif back = Exif.read(JpegTurn.turned(body, 4 - quarters).open());
                check(back.orientation == before.orientation, "and back " + f);
            }
        }
        // A JFIF segment stays first.
        byte[] out = all(JpegTurn.turned(new ByteBody(jpeg(null)), 1).open());
        check((out[3] & 255) == 0xe0 && (out[12] & 255) == 0xe1 && out.length == 11 + 36 + 8,
                "order " + out.length);
        ByteBody same = new ByteBody(files[0]);
        check(JpegTurn.turned(same, 0) == same && JpegTurn.turned(same, 4) == same, "no turn");
        check(JpegTurn.turned(new ByteBody(new byte[] {(byte) 0x89, 'P', 'N', 'G'}), 1) == null,
                "not a JPEG");

        Random random = new Random(33);
        for (int i = 0; i < 50000; i++) {
            byte[] good = files[random.nextInt(files.length)];
            byte[] bad = Arrays.copyOf(good, i % 2 == 0 ? good.length
                    : random.nextInt(good.length + 1));
            for (int j = 1 + random.nextInt(4); j > 0 && bad.length > 0; j--) {
                bad[random.nextInt(bad.length)] = (byte) (random.nextBoolean() ? random.nextInt()
                        : random.nextBoolean() ? 255 : 127);
            }
            // Nothing but IOException may be thrown, and a body keeps its word.
            RequestBody body = JpegTurn.turned(new ByteBody(bad), 1 + random.nextInt(3));
            if (body != null) {
                check(all(body.open()).length == body.length(), "damaged length");
                Checks.count--;
            }
        }
        check(true, "damaged files turned");
    }

    /* Where the marker's segment starts. */
    private static int find(byte[] file, int marker) {
        for (int i = file.length - 2; i >= 0; i--) {
            if ((file[i] & 255) == 0xff && (file[i + 1] & 255) == marker) {
                return i;
            }
        }
        throw new AssertionError("no marker");
    }

    /* As exif(), but the directory about the picture has no orientation. */
    private static byte[] plainExif(byte[] thumbnail, ByteOrder order) {
        byte[] data = exif(thumbnail, order, false);
        ByteBuffer.wrap(data).order(order).putShort(6 + 8 + 2, (short) 0x0100);
        return data;
    }

    private static void names() {
        equal("image/jpeg", FileNames.pictureType("DSC00001.JPG"), "jpg");
        equal("image/jpeg", FileNames.pictureType("a.jpeg"), "jpeg");
        equal("image/png", FileNames.pictureType("a.b.Png"), "png");
        equal("image/gif", FileNames.pictureType("a.gif"), "gif");
        check(FileNames.pictureType("a.3gp") == null && FileNames.pictureType("jpg") == null,
                "others");
        equal("video/mp4", FileNames.videoType("MOV00001.3GP"), "3gp");
        equal("video/mp4", FileNames.videoType("a.mp4"), "mp4");
        check(FileNames.videoType("a.jpg") == null && FileNames.videoType("mp4") == null
                && FileNames.videoType("a.amr") == null, "not a video");
        equal("video/mp4", FileNames.type("a.3gp"), "either: video");
        equal("image/png", FileNames.type("a.png"), "either: picture");
        check(FileNames.type("notes.txt") == null, "either: neither");
        equal("b.jpg", FileNames.last("file:///c:/a/b.jpg"), "last part");
    }

    /* A JPEG file with a JFIF segment, then an APP1 segment if one is given. */
    private static byte[] jpeg(byte[] app1) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe0, 0, 7,
                'J', 'F', 'I', 'F', 0});
        if (app1 != null) {
            out.write(0xff);
            // A fill byte before the marker is allowed.
            out.write(0xff);
            out.write(0xe1);
            out.write((app1.length + 2) >> 8);
            out.write(app1.length + 2);
            out.write(app1);
        }
        out.write(new byte[] {(byte) 0xff, (byte) 0xda, 0, 2, 5, 6, (byte) 0xff, (byte) 0xd9});
        return out.toByteArray();
    }

    /* The Exif structure: one entry about the picture, then the thumbnail's two. */
    private static byte[] exif(byte[] thumbnail, ByteOrder order, boolean shortValues) {
        int second = 8 + 2 + 12 + 4;
        int start = second + 2 + 2 * 12 + 4;
        ByteBuffer b = ByteBuffer.allocate(6 + start + thumbnail.length);
        b.put("Exif\0\0".getBytes());
        ByteBuffer t = b.slice().order(order);
        t.put((byte) (order == ByteOrder.LITTLE_ENDIAN ? 'I' : 'M'));
        t.put(t.get(0));
        t.putShort((short) 42).putInt(8);
        t.putShort((short) 1).putShort((short) 0x0112).putShort((short) 3).putInt(1);
        t.putShort((short) 1).putShort((short) 0).putInt(second);
        t.putShort((short) 2);
        entry(t, 0x0201, start, shortValues);
        entry(t, 0x0202, thumbnail.length, shortValues);
        t.putInt(0);
        t.put(thumbnail);
        return b.array();
    }

    private static void entry(ByteBuffer t, int tag, int value, boolean asShort) {
        t.putShort((short) tag).putShort((short) (asShort ? 3 : 4)).putInt(1);
        if (asShort) {
            t.putShort((short) value).putShort((short) 0);
        } else {
            t.putInt(value);
        }
    }

    private static byte[] pcm(short[] samples, int rate, int channels) throws IOException {
        ByteBuffer data = ByteBuffer.allocate(2 * samples.length).order(ByteOrder.LITTLE_ENDIAN);
        data.asShortBuffer().put(samples);
        AudioFormat format = new AudioFormat(rate, 16, channels, true, false);
        AudioInputStream in = new AudioInputStream(new ByteArrayInputStream(data.array()),
                format, samples.length / channels);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        AudioSystem.write(in, AudioFileFormat.Type.WAVE, out);
        return out.toByteArray();
    }

    private static byte[] all(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }
}
