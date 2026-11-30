package arena.store;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * One captured block on its way to Are.na. Change it only inside a block
 * synchronized on its Outbox, then call Outbox.save().
 */
public final class Item {
    public static final int NOTE = 0;
    public static final int PHOTO = 1;

    /** Kept, but the user has not said where it goes. */
    public static final int DRAFT = 0;
    /** To be sent. */
    public static final int QUEUED = 1;
    /** Refused; nothing happens until the user acts. */
    public static final int FAILED = 2;

    private static final int VERSION = 1;
    private static final int MAX_CHANNELS = 20;

    /** The number in the outbox. Later captures have higher ones. */
    public int id;
    public int kind;
    public int state = DRAFT;
    /** Random, and stored with the block, so that we can recognise it. */
    public String mark = "";
    /** When captured, in System.currentTimeMillis() time. */
    public long created;
    public String text = "";
    public String title = "";
    public String description = "";
    public long[] channels = new long[0];
    /** The photo's entry in the media store, or 0, and its length. */
    public int media;
    public int size;
    /* The last upload address, if any, and when it was given out. */
    public String uploadUrl = "";
    public String uploadKey = "";
    public long presigned;
    /** The file is on the upload server. */
    public boolean uploaded;
    /** The request to create the block may have reached Are.na. */
    public boolean maybeSent;
    /** Tries that came to nothing. */
    public int attempts;
    /** Why the last try failed, or empty. */
    public String problem = "";

    /** Set once the item has left the outbox. Not stored. */
    public boolean removed;

    /** Drops what is known about an upload, so that it is done again. */
    public void forgetUpload() {
        uploadUrl = "";
        uploadKey = "";
        presigned = 0;
        uploaded = false;
    }

    byte[] encode() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(VERSION);
        out.writeByte(kind);
        out.writeByte(state);
        out.writeUTF(mark);
        out.writeLong(created);
        writeLong(out, text);
        writeLong(out, title);
        writeLong(out, description);
        out.writeByte(channels.length);
        for (int i = 0; i < channels.length; i++) {
            out.writeLong(channels[i]);
        }
        out.writeInt(media);
        out.writeInt(size);
        out.writeUTF(uploadUrl);
        out.writeUTF(uploadKey);
        out.writeLong(presigned);
        out.writeBoolean(uploaded);
        out.writeBoolean(maybeSent);
        out.writeInt(attempts);
        writeLong(out, problem);
        out.close();
        return bytes.toByteArray();
    }

    /* Null if the bytes are not an item. */
    static Item decode(int id, byte[] data) {
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
            if (in.readByte() != VERSION) {
                return null;
            }
            Item item = new Item();
            item.id = id;
            item.kind = in.readByte();
            item.state = in.readByte();
            item.mark = in.readUTF();
            item.created = in.readLong();
            item.text = readLong(in);
            item.title = readLong(in);
            item.description = readLong(in);
            int count = in.readByte();
            if (count < 0 || count > MAX_CHANNELS) {
                return null;
            }
            item.channels = new long[count];
            for (int i = 0; i < count; i++) {
                item.channels[i] = in.readLong();
            }
            item.media = in.readInt();
            item.size = in.readInt();
            item.uploadUrl = in.readUTF();
            item.uploadKey = in.readUTF();
            item.presigned = in.readLong();
            item.uploaded = in.readBoolean();
            item.maybeSent = in.readBoolean();
            item.attempts = in.readInt();
            item.problem = readLong(in);
            return item;
        } catch (IOException e) {
            return null;
        }
    }

    /* writeUTF stops at 65535 bytes, which a long note could pass. */
    private static void writeLong(DataOutputStream out, String s) throws IOException {
        out.writeInt(s.length());
        out.writeChars(s);
    }

    private static String readLong(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length < 0 || length > 100000) {
            throw new IOException("Bad length");
        }
        char[] chars = new char[length];
        for (int i = 0; i < length; i++) {
            chars[i] = in.readChar();
        }
        return new String(chars);
    }
}
