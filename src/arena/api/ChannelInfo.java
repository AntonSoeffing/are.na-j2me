package arena.api;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/** What a channel's page says about it. */
public final class ChannelInfo {
    private static final int VERSION = 1;

    public String title = "";
    public String owner = "";
    public String description = "";
    /** Channel.OPEN, CLOSED or PRIVATE. */
    public int visibility = Channel.PRIVATE;
    public int blocks;
    public int channels;
    public int collaborators;
    /** -1 until known. */
    public int followers = -1;
    /** Seconds since 1970, or 0 if unknown. */
    public long created;
    public long updated;

    public byte[] encode() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(VERSION);
        out.writeUTF(title);
        out.writeUTF(owner);
        out.writeUTF(description);
        out.writeByte(visibility);
        out.writeInt(blocks);
        out.writeInt(channels);
        out.writeInt(collaborators);
        out.writeInt(followers);
        out.writeLong(created);
        out.writeLong(updated);
        out.close();
        return bytes.toByteArray();
    }

    /** What encode() stored, or null if this is not it. */
    public static ChannelInfo decode(byte[] data) {
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
            if (in.readByte() != VERSION) {
                return null;
            }
            ChannelInfo info = new ChannelInfo();
            info.title = in.readUTF();
            info.owner = in.readUTF();
            info.description = in.readUTF();
            info.visibility = in.readByte();
            info.blocks = in.readInt();
            info.channels = in.readInt();
            info.collaborators = in.readInt();
            info.followers = in.readInt();
            info.created = in.readLong();
            info.updated = in.readLong();
            return info;
        } catch (IOException e) {
            return null;
        }
    }
}
