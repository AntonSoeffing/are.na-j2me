package arena.json;

import java.io.IOException;
import java.io.InputStream;

/**
 * Pull parser for UTF-8 JSON that holds only what the caller asks for. Use it
 * like this:
 * <pre>
 * reader.beginObject();
 * while (reader.hasNext()) {
 *     if (reader.nextName().equals("id")) id = reader.nextLong();
 *     else reader.skipValue();
 * }
 * reader.endObject();
 * </pre>
 * Strings longer than MAX_STRING characters are cut off. Skipped values are
 * only checked for matching brackets and quotes.
 */
public final class JsonReader {
    public static final int OBJECT = 1;
    public static final int ARRAY = 2;
    public static final int STRING = 3;
    public static final int NUMBER = 4;
    public static final int BOOLEAN = 5;
    public static final int NULL = 6;

    public static final int MAX_STRING = 16 * 1024;
    private static final int MAX_DEPTH = 32;

    private final InputStream in;
    private final byte[] buffer = new byte[512];
    private int position;
    private int limit;

    /* The open containers: whether each is an object, and has had an item. */
    private final boolean[] object = new boolean[MAX_DEPTH];
    private final boolean[] used = new boolean[MAX_DEPTH];
    private int depth;
    /* The comma before the next item has been dealt with. */
    private boolean separated;
    /* A name has been read and its value has not. */
    private boolean named;

    public JsonReader(InputStream in) {
        this.in = in;
    }

    /** The type of the next value. */
    public int peek() throws IOException {
        separate();
        int c = look();
        if (c == '{') {
            return OBJECT;
        }
        if (c == '[') {
            return ARRAY;
        }
        if (c == '"') {
            return STRING;
        }
        if (c == 't' || c == 'f') {
            return BOOLEAN;
        }
        if (c == 'n') {
            return NULL;
        }
        if (c == '-' || (c >= '0' && c <= '9')) {
            return NUMBER;
        }
        throw bad("a value expected");
    }

    /** Whether the object or array being read has another item. */
    public boolean hasNext() throws IOException {
        separate();
        int c = look();
        return c != '}' && c != ']';
    }

    public void beginObject() throws IOException {
        begin('{', true);
    }

    public void endObject() throws IOException {
        end('}', true);
    }

    public void beginArray() throws IOException {
        begin('[', false);
    }

    public void endArray() throws IOException {
        end(']', false);
    }

    public String nextName() throws IOException {
        if (depth == 0 || !object[depth - 1] || named) {
            throw bad("no name here");
        }
        separate();
        expect('"');
        String name = string();
        expect(':');
        named = true;
        separated = false;
        return name;
    }

    public String nextString() throws IOException {
        value();
        expect('"');
        return string();
    }

    /** A string, or null if the value is null. */
    public String nextStringOrNull() throws IOException {
        if (peek() == NULL) {
            nextNull();
            return null;
        }
        return nextString();
    }

    /** A whole number that fits a long. */
    public long nextLong() throws IOException {
        value();
        String text = word();
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            throw bad("a whole number expected");
        }
    }

    public boolean nextBoolean() throws IOException {
        value();
        String text = word();
        if (text.equals("true")) {
            return true;
        }
        if (text.equals("false")) {
            return false;
        }
        throw bad("true or false expected");
    }

    public void nextNull() throws IOException {
        value();
        if (!word().equals("null")) {
            throw bad("null expected");
        }
    }

    public void skipValue() throws IOException {
        value();
        int c = look();
        if (c == '"') {
            position++;
            skipString();
        } else if (c == '{' || c == '[') {
            int open = 0;
            do {
                c = next();
                if (c == '{' || c == '[') {
                    open++;
                } else if (c == '}' || c == ']') {
                    open--;
                } else if (c == '"') {
                    skipString();
                }
            } while (open > 0);
        } else if (word().length() == 0) {
            throw bad("a value expected");
        }
    }

    /**
     * Reads to the end of the input, which must hold nothing more. For a
     * compressed response this also gets its checksum verified.
     */
    public void expectEnd() throws IOException {
        if (depth != 0) {
            throw bad("unfinished");
        }
        while (position < limit || fill()) {
            if (!isSpace(buffer[position++])) {
                throw bad("text after the end");
            }
        }
    }

    private void begin(char open, boolean isObject) throws IOException {
        value();
        expect(open);
        if (depth == MAX_DEPTH) {
            throw bad("nested too deeply");
        }
        object[depth] = isObject;
        used[depth] = false;
        depth++;
    }

    private void end(char close, boolean isObject) throws IOException {
        // A comma consumed for an item that never came is an error.
        if (depth == 0 || object[depth - 1] != isObject || named
                || (separated && used[depth - 1])) {
            throw bad("cannot close here");
        }
        expect(close);
        depth--;
        separated = false;
    }

    /* Consumes the comma between two items, once. */
    private void separate() throws IOException {
        if (depth == 0 || named || separated) {
            return;
        }
        if (used[depth - 1]) {
            int c = look();
            if (c == '}' || c == ']') {
                return;
            }
            expect(',');
            separated = true;
            c = look();
            if (c == '}' || c == ']') {
                throw bad("comma before the end");
            }
        } else {
            separated = true;
        }
    }

    /* Moves the state past the value that is about to be read. */
    private void value() throws IOException {
        if (depth == 0) {
            return;
        }
        if (object[depth - 1]) {
            if (!named) {
                throw bad("name expected first");
            }
        } else {
            separate();
            if (!separated) {
                throw bad("no more items");
            }
        }
        named = false;
        separated = false;
        used[depth - 1] = true;
    }

    /* A number or literal: everything up to the next delimiter. */
    private String word() throws IOException {
        look();
        StringBuffer s = new StringBuffer();
        while (position < limit || fill()) {
            int c = buffer[position] & 255;
            if (c == ',' || c == '}' || c == ']' || isSpace(c)) {
                break;
            }
            if (s.length() < 64) {
                s.append((char) c);
            }
            position++;
        }
        return s.toString();
    }

    /* The rest of a string whose opening quote has been read. */
    private String string() throws IOException {
        StringBuffer s = new StringBuffer();
        while (true) {
            int c = next();
            if (c == '"') {
                return s.toString();
            }
            if (c == '\\') {
                c = escape();
            } else if (c >= 128) {
                c = utf8(c);
            }
            if (c >= 0x10000) {
                if (s.length() < MAX_STRING - 1) {
                    c -= 0x10000;
                    s.append((char) (0xd800 + (c >> 10)));
                    s.append((char) (0xdc00 + (c & 0x3ff)));
                }
            } else if (s.length() < MAX_STRING) {
                s.append((char) c);
            }
        }
    }

    private void skipString() throws IOException {
        int c = next();
        while (c != '"') {
            if (c == '\\') {
                next();
            }
            c = next();
        }
    }

    private int escape() throws IOException {
        int c = next();
        switch (c) {
        case '"':
        case '\\':
        case '/':
            return c;
        case 'b':
            return '\b';
        case 'f':
            return '\f';
        case 'n':
            return '\n';
        case 'r':
            return '\r';
        case 't':
            return '\t';
        case 'u':
            int value = 0;
            for (int i = 0; i < 4; i++) {
                int digit = Character.digit((char) next(), 16);
                if (digit < 0) {
                    throw bad("bad \\u escape");
                }
                value = value * 16 + digit;
            }
            return value;
        default:
            throw bad("bad escape");
        }
    }

    /* Decodes the character starting with this byte; U+FFFD if it is broken. */
    private int utf8(int first) throws IOException {
        int more;
        int c;
        int least;
        if ((first & 0xe0) == 0xc0) {
            more = 1;
            c = first & 0x1f;
            least = 0x80;
        } else if ((first & 0xf0) == 0xe0) {
            more = 2;
            c = first & 0x0f;
            least = 0x800;
        } else if ((first & 0xf8) == 0xf0) {
            more = 3;
            c = first & 0x07;
            least = 0x10000;
        } else {
            return 0xfffd;
        }
        while (more-- > 0) {
            if ((position == limit && !fill()) || (buffer[position] & 0xc0) != 0x80) {
                return 0xfffd;
            }
            c = (c << 6) | (buffer[position++] & 0x3f);
        }
        return c < least || c > 0x10ffff ? 0xfffd : c;
    }

    private void expect(char wanted) throws IOException {
        if (look() != wanted) {
            throw bad("'" + wanted + "' expected");
        }
        position++;
    }

    /* The next character that is not white space, without consuming it. */
    private int look() throws IOException {
        while (true) {
            if (position == limit && !fill()) {
                throw bad("cut short");
            }
            int c = buffer[position] & 255;
            if (!isSpace(c)) {
                return c;
            }
            position++;
        }
    }

    private int next() throws IOException {
        if (position == limit && !fill()) {
            throw bad("cut short");
        }
        return buffer[position++] & 255;
    }

    private boolean fill() throws IOException {
        int n = 0;
        while (n == 0) {
            n = in.read(buffer, 0, buffer.length);
        }
        if (n < 0) {
            return false;
        }
        position = 0;
        limit = n;
        return true;
    }

    private static boolean isSpace(int c) {
        return c == ' ' || c == '\n' || c == '\r' || c == '\t';
    }

    private static IOException bad(String what) {
        return new IOException("Bad JSON: " + what);
    }
}
