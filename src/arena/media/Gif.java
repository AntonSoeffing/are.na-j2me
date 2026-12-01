package arena.media;

/**
 * The frames of an animated GIF, one after another, at a size that fits a given
 * box. The file may still be arriving. Only the pixels that are shown are kept,
 * so a large file needs no more memory than a small one; decoding one frame
 * still takes time in proportion to its full size. After the last frame comes
 * the first again. What is see-through shows white.
 *
 * Use from one thread.
 */
public final class Gif {
    private static final int EXTENSION = 0x21;
    private static final int IMAGE = 0x2c;
    private static final int TRAILER = 0x3b;
    private static final int GRAPHICS = 0xf9;
    private static final int WHITE = 0xffffffff;
    private static final int MAX_CODES = 4096;
    /* A frame larger than this would take the phone too long. */
    private static final int MAX_PIXELS = 1500 * 1000;
    /* What browsers do with a frame that asks for no time at all. */
    private static final int SHORTEST = 20;
    private static final int USUAL = 100;

    private static final int CLEAR_AFTER = 2;
    private static final int RESTORE_AFTER = 3;

    private final int maxWidth;
    private final int maxHeight;

    private byte[] data;
    private int length;
    private boolean finished;

    /* The size of the whole picture, and the size it is shown at. */
    private int sourceWidth;
    private int sourceHeight;
    private int width;
    private int height;
    /* For each column and row of the source, the one shown it becomes, or -1. */
    private int[] columns;
    private int[] rows;
    private int[] pixels;
    private int[] saved;
    private int[] screenColors;

    /* Where the first frame starts, and the next. */
    private int start;
    private int position;
    /* Frames decoded since the start, and in the whole file once it is known. */
    private int index;
    private int count;
    private boolean broken;

    /* About the frame now shown. */
    private int delay = USUAL;
    private int disposal;
    private int left;
    private int top;
    private int right;
    private int bottom;

    private final short[] prefix = new short[MAX_CODES];
    private final byte[] suffix = new byte[MAX_CODES];
    private final byte[] stack = new byte[MAX_CODES + 1];

    public Gif(int maxWidth, int maxHeight) {
        this.maxWidth = maxWidth;
        this.maxHeight = maxHeight;
    }

    /**
     * The file as far as it is here. Bytes given before must be the same.
     *
     * @param finished no more will come, whether or not the file is whole
     */
    public void source(byte[] data, int length, boolean finished) {
        this.data = data;
        this.length = length;
        this.finished = finished;
    }

    /** The width the frames have; 0 until the first one. */
    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    /** The frame last decoded, row by row. Changes with each next(). */
    public int[] pixels() {
        return pixels;
    }

    /** The place of the frame last decoded in the file, from 1. */
    public int frame() {
        return index;
    }

    /** Milliseconds the frame last decoded is to be shown. */
    public int delay() {
        return delay;
    }

    /** Whether there is nothing to animate: one frame, or a file of no use. */
    public boolean isStill() {
        return broken || count == 1;
    }

    /**
     * Decodes the frame that comes next.
     *
     * @return false if there is none: it has not arrived yet, the picture is
     *         still, or the file cannot be read
     */
    public boolean next() {
        if (broken || (start == 0 && !header())) {
            return false;
        }
        int end = frameEnd(position);
        if (end < 0) {
            // The end of the file, or as much of it as there will be.
            if (end == -2 || finished) {
                count = index;
                if (index <= 1) {
                    broken = index == 0;
                    return false;
                }
                position = start;
                index = 0;
                disposal = 0;
                fill(0, 0, sourceWidth, sourceHeight);
                end = frameEnd(position);
                if (end < 0) {
                    broken = true;
                    return false;
                }
            } else {
                return false;
            }
        }
        decode(position);
        position = end;
        index++;
        return true;
    }

    private boolean header() {
        if (length < 13) {
            return false;
        }
        if (data[0] != 'G' || data[1] != 'I' || data[2] != 'F') {
            broken = true;
            return false;
        }
        int flags = data[10] & 255;
        int at = 13;
        if ((flags & 0x80) != 0) {
            int size = 2 << (flags & 7);
            if (length < at + 3 * size) {
                return false;
            }
            screenColors = colors(at, size);
            at += 3 * size;
        }
        sourceWidth = number(6);
        sourceHeight = number(8);
        if (sourceWidth <= 0 || sourceHeight <= 0
                || (long) sourceWidth * sourceHeight > MAX_PIXELS) {
            broken = true;
            return false;
        }
        width = sourceWidth;
        height = sourceHeight;
        if (width > maxWidth || height > maxHeight) {
            width = maxWidth;
            height = sourceHeight * maxWidth / sourceWidth;
            if (height > maxHeight) {
                height = maxHeight;
                width = sourceWidth * maxHeight / sourceHeight;
            }
            width = Math.max(width, 1);
            height = Math.max(height, 1);
        }
        columns = sampled(sourceWidth, width);
        rows = sampled(sourceHeight, height);
        pixels = new int[width * height];
        fill(0, 0, sourceWidth, sourceHeight);
        start = at;
        position = at;
        return true;
    }

    /* Which of the source's lines are shown, taking the middle one of each run. */
    private static int[] sampled(int from, int to) {
        int[] map = new int[from];
        for (int i = 0; i < from; i++) {
            map[i] = -1;
        }
        for (int i = 0; i < to; i++) {
            map[(int) ((2L * i + 1) * from / (2 * to))] = i;
        }
        return map;
    }

    /*
     * Where the frame starting here ends: -1 if it has not all arrived, -2 if
     * there is no further frame.
     */
    private int frameEnd(int at) {
        while (true) {
            if (at >= length) {
                return -1;
            }
            int kind = data[at] & 255;
            if (kind == EXTENSION) {
                at = blocksEnd(at + 2);
                if (at < 0) {
                    return -1;
                }
            } else if (kind == IMAGE) {
                if (at + 10 > length) {
                    return -1;
                }
                int flags = data[at + 9] & 255;
                at += 10 + ((flags & 0x80) != 0 ? 3 * (2 << (flags & 7)) : 0);
                return blocksEnd(at + 1);
            } else {
                // The trailer, or rubbish where a frame should be.
                return -2;
            }
        }
    }

    /* The end of a chain of blocks, or -1 if it has not all arrived. */
    private int blocksEnd(int at) {
        while (at < length) {
            int size = data[at] & 255;
            at += size + 1;
            if (size == 0) {
                return at;
            }
        }
        return -1;
    }

    /* The frame at this place, which has wholly arrived, onto the pixels. */
    private void decode(int at) {
        // First what the frame before asked to have done after it.
        if (disposal == CLEAR_AFTER) {
            fill(left, top, right, bottom);
        } else if (disposal == RESTORE_AFTER && saved != null) {
            System.arraycopy(saved, 0, pixels, 0, pixels.length);
        }
        disposal = 0;
        delay = USUAL;
        int transparent = -1;
        while ((data[at] & 255) == EXTENSION) {
            if ((data[at + 1] & 255) == GRAPHICS && (data[at + 2] & 255) >= 4) {
                int flags = data[at + 3] & 255;
                disposal = (flags >> 2) & 7;
                int time = number(at + 4) * 10;
                delay = time < SHORTEST ? USUAL : time;
                transparent = (flags & 1) != 0 ? data[at + 6] & 255 : -1;
            }
            at = blocksEnd(at + 2);
        }
        left = number(at + 1);
        top = number(at + 3);
        int frameWidth = number(at + 5);
        int frameHeight = number(at + 7);
        right = left + frameWidth;
        bottom = top + frameHeight;
        int flags = data[at + 9] & 255;
        at += 10;
        int[] colors = screenColors;
        if ((flags & 0x80) != 0) {
            colors = colors(at, 2 << (flags & 7));
            at += 3 * (2 << (flags & 7));
        }
        if (disposal == RESTORE_AFTER) {
            if (saved == null) {
                saved = new int[pixels.length];
            }
            System.arraycopy(pixels, 0, saved, 0, pixels.length);
        }
        if (colors != null && frameWidth > 0 && frameHeight > 0) {
            unpack(at, colors, transparent, frameWidth, frameHeight, (flags & 0x40) != 0);
        }
    }

    /* The LZW coded picture that starts here with its smallest code size. */
    private void unpack(int at, int[] colors, int transparent, int frameWidth, int frameHeight,
            boolean interlaced) {
        int smallest = data[at++] & 255;
        if (smallest < 1 || smallest > 8) {
            return;
        }
        int clear = 1 << smallest;
        int end = clear + 1;
        int size = smallest + 1;
        int free = clear + 2;
        int previous = -1;
        int first = 0;
        int bits = 0;
        int held = 0;
        int inBlock = 0;

        int x = 0;
        int y = 0;
        int pass = 0;
        int row = rowStart(top);

        while (true) {
            while (held < size) {
                if (inBlock == 0) {
                    inBlock = data[at++] & 255;
                    if (inBlock == 0) {
                        return;
                    }
                }
                bits |= (data[at++] & 255) << held;
                held += 8;
                inBlock--;
            }
            int code = bits & ((1 << size) - 1);
            bits >>>= size;
            held -= size;
            if (code == clear) {
                size = smallest + 1;
                free = clear + 2;
                previous = -1;
                continue;
            }
            if (code == end) {
                return;
            }
            int depth = 0;
            if (previous < 0) {
                if (code >= clear) {
                    return;
                }
                first = code;
                stack[depth++] = (byte) code;
            } else {
                int from = code;
                if (from >= free) {
                    if (from > free) {
                        return;
                    }
                    stack[depth++] = (byte) first;
                    from = previous;
                }
                while (from >= clear) {
                    if (depth >= MAX_CODES) {
                        return;
                    }
                    stack[depth++] = suffix[from];
                    from = prefix[from];
                }
                first = from;
                stack[depth++] = (byte) from;
                if (free < MAX_CODES) {
                    prefix[free] = (short) previous;
                    suffix[free] = (byte) first;
                    free++;
                    if (free == 1 << size && size < 12) {
                        size++;
                    }
                }
            }
            previous = code;
            while (depth > 0) {
                int color = stack[--depth] & 255;
                if (row >= 0 && color != transparent && color < colors.length
                        && left + x < sourceWidth) {
                    int column = columns[left + x];
                    if (column >= 0) {
                        pixels[row + column] = colors[color];
                    }
                }
                if (++x == frameWidth) {
                    x = 0;
                    if (!interlaced) {
                        y++;
                    } else {
                        // Every eighth row, then those between, in four rounds.
                        y += pass == 0 ? 8 : 16 >> pass;
                        while (y >= frameHeight && pass < 3) {
                            pass++;
                            y = 8 >> pass;
                        }
                    }
                    if (y >= frameHeight) {
                        return;
                    }
                    row = rowStart(top + y);
                }
            }
        }
    }

    /* Where in the pixels a row of the source goes, or -1 if it is not shown. */
    private int rowStart(int y) {
        return y < sourceHeight && rows[y] >= 0 ? rows[y] * width : -1;
    }

    /* Whites out this part of the source. */
    private void fill(int fromX, int fromY, int toX, int toY) {
        for (int y = fromY; y < toY && y < sourceHeight; y++) {
            int row = rowStart(y);
            if (row < 0) {
                continue;
            }
            for (int x = fromX; x < toX && x < sourceWidth; x++) {
                if (columns[x] >= 0) {
                    pixels[row + columns[x]] = WHITE;
                }
            }
        }
    }

    private int[] colors(int at, int size) {
        int[] colors = new int[size];
        for (int i = 0; i < size; i++) {
            colors[i] = 0xff000000 | (data[at + 3 * i] & 255) << 16
                    | (data[at + 3 * i + 1] & 255) << 8 | (data[at + 3 * i + 2] & 255);
        }
        return colors;
    }

    /* Two bytes, the lower one first. */
    private int number(int at) {
        return (data[at] & 255) | (data[at + 1] & 255) << 8;
    }
}
