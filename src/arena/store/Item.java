package arena.store;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/**
 * One captured block on its way to Are.na, or channels an existing block is to
 * be connected to. Change it only inside a block synchronized on its Outbox,
 * then call Outbox.save().
 */
public final class Item {
    public static final int NOTE = 0;
    /** A picture from the camera, kept in the app. */
    public static final int PHOTO = 1;
    /** A recording, kept in the app as a WAV file. */
    public static final int VOICE = 2;
    /** A picture file on the phone, which is sent from where it is. */
    public static final int FILE = 3;
    /**
     * A block that is on Are.na already, to be connected to the channels. Those
     * it has reached are taken off the list.
     */
    public static final int CONNECT = 4;

    /** Kept, but the user has not said where it goes. */
    public static final int DRAFT = 0;
    /** To be sent. */
    public static final int QUEUED = 1;
    /** Refused; nothing happens until the user acts. */
    public static final int FAILED = 2;

    /*
     * 1, written by 0.3, ends before the file; 2, by 0.4.0, before the turn; 3,
     * by 0.4.1 to 0.4.3, before the block; 4, by 0.5, before the removals; 5,
     * by 0.6 and 0.7, before the turn in line.
     */
    private static final int VERSION = 6;
    /* More channels than one block is likely to be taken out of at once. */
    private static final int MAX_REMOVALS = 200;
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
    /** The photo's or recording's entry in the media store, or 0. */
    public int media;
    /** The length of the photo, recording or file. */
    public int size;
    /** The URL of the file on the phone, or empty. */
    public String file = "";
    /** Quarters clockwise the file is to be turned when sent. */
    public int turn;
    /** The id of the block to connect, or 0. The text then names it. */
    public long block;
    /** The channels the block is to be taken out of. */
    public long[] removals = new long[0];
    /** For each of those, the id of the connection, or 0 if it must be found. */
    public long[] removalIds = new long[0];
    /* The last upload address, if any, and when it was given out. */
    public String uploadUrl = "";
    public String uploadKey = "";
    public long presigned;
    /** The file is on the upload server. */
    public boolean uploaded;
    /** The request to create the block may have reached Are.na. */
    public boolean maybeSent;
    /**
     * When it was put in line, counted up: those queued together share a number.
     * Higher ones are sent first.
     */
    public long queued;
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
        out.writeUTF(file);
        out.writeByte(turn);
        out.writeLong(block);
        out.writeInt(removals.length);
        for (int i = 0; i < removals.length; i++) {
            out.writeLong(removals[i]);
            out.writeLong(removalIds[i]);
        }
        out.writeLong(queued);
        out.close();
        return bytes.toByteArray();
    }

    /* Null if the bytes are not an item. */
    static Item decode(int id, byte[] data) {
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
            int version = in.readByte();
            if (version < 1 || version > VERSION) {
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
            if (version >= 2) {
                item.file = in.readUTF();
            }
            if (version >= 3) {
                item.turn = in.readByte();
            }
            if (version >= 4) {
                item.block = in.readLong();
            }
            if (version >= 5) {
                int removals = in.readInt();
                if (removals < 0 || removals > MAX_REMOVALS) {
                    return null;
                }
                item.removals = new long[removals];
                item.removalIds = new long[removals];
                for (int i = 0; i < removals; i++) {
                    item.removals[i] = in.readLong();
                    item.removalIds[i] = in.readLong();
                }
            }
            if (version >= 6) {
                item.queued = in.readLong();
            }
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
