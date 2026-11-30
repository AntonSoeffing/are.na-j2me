package arena.json;

/**
 * Builds a JSON text. Everything outside ASCII is escaped, so that the bytes do
 * not depend on how the phone encodes UTF-8.
 * <pre>
 * writer.beginObject().name("id").value(1).endObject();
 * </pre>
 */
public final class JsonWriter {
    private static final String HEX = "0123456789abcdef";

    private final StringBuffer out = new StringBuffer();
    /* Whether the next name or value follows another one. */
    private boolean comma;

    public JsonWriter beginObject() {
        separate();
        out.append('{');
        comma = false;
        return this;
    }

    public JsonWriter endObject() {
        out.append('}');
        comma = true;
        return this;
    }

    public JsonWriter beginArray() {
        separate();
        out.append('[');
        comma = false;
        return this;
    }

    public JsonWriter endArray() {
        out.append(']');
        comma = true;
        return this;
    }

    public JsonWriter name(String name) {
        separate();
        string(name);
        out.append(':');
        comma = false;
        return this;
    }

    public JsonWriter value(String value) {
        separate();
        string(value);
        comma = true;
        return this;
    }

    public JsonWriter value(long value) {
        separate();
        out.append(value);
        comma = true;
        return this;
    }

    /** The text so far, all of it ASCII. */
    public byte[] toBytes() {
        byte[] bytes = new byte[out.length()];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) out.charAt(i);
        }
        return bytes;
    }

    private void separate() {
        if (comma) {
            out.append(',');
        }
    }

    private void string(String s) {
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') {
                out.append('\\').append(c);
            } else if (c == '\n') {
                out.append("\\n");
            } else if (c < ' ' || c >= 127) {
                out.append("\\u");
                for (int shift = 12; shift >= 0; shift -= 4) {
                    out.append(HEX.charAt((c >> shift) & 15));
                }
            } else {
                out.append(c);
            }
        }
        out.append('"');
    }
}
