package arena.store;

import arena.api.Channel;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

/** The cached channel list and when it was fetched. Never changes once made. */
public final class ChannelList {
    /** The list is refreshed at start-up once it is this old. */
    public static final long MAX_AGE = 24L * 60 * 60 * 1000;

    /* 1, written up to 0.4, does not say which channels a search found. */
    private static final int VERSION = 2;
    private static final int MAX_TEXT = 200;

    /** When the list was fetched, in System.currentTimeMillis() time. */
    public final long synced;
    private final Channel[] channels;

    public ChannelList(long synced, Channel[] channels) {
        this.synced = synced;
        this.channels = channels;
    }

    public int size() {
        return channels.length;
    }

    public Channel get(int index) {
        return channels[index];
    }

    /** This list with a channel put first, in place of any with its id. */
    public ChannelList with(Channel channel) {
        int others = 0;
        for (int i = 0; i < channels.length; i++) {
            if (channels[i].id != channel.id) {
                others++;
            }
        }
        Channel[] all = new Channel[others + 1];
        all[0] = channel;
        int n = 1;
        for (int i = 0; i < channels.length; i++) {
            if (channels[i].id != channel.id) {
                all[n++] = channels[i];
            }
        }
        return new ChannelList(synced, all);
    }

    /** This list with a channel found by a search put last, unless it is in it. */
    public ChannelList including(Channel channel) {
        if (find(channel.id) != null) {
            return this;
        }
        Channel[] all = new Channel[channels.length + 1];
        System.arraycopy(channels, 0, all, 0, channels.length);
        all[channels.length] = channel.asFound();
        return new ChannelList(synced, all);
    }

    /**
     * This list, freshly fetched, with the channels an earlier one had from a
     * search, as far as they are among these.
     *
     * @param old may be null
     */
    public ChannelList keeping(ChannelList old, long[] ids) {
        ChannelList all = this;
        for (int i = 0; old != null && i < old.size(); i++) {
            Channel c = old.get(i);
            for (int j = 0; c.found && j < ids.length; j++) {
                if (ids[j] == c.id) {
                    all = all.including(c);
                    break;
                }
            }
        }
        return all;
    }

    /** The channel with this id, or null. */
    public Channel find(long id) {
        for (int i = 0; i < channels.length; i++) {
            if (channels[i].id == id) {
                return channels[i];
            }
        }
        return null;
    }

    /** Old, or dated in the future because the phone's clock has changed. */
    public boolean isStale(long now) {
        return now - synced >= MAX_AGE || synced > now;
    }

    public byte[] encode() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(VERSION);
        out.writeLong(synced);
        out.writeInt(channels.length);
        for (int i = 0; i < channels.length; i++) {
            Channel c = channels[i];
            out.writeLong(c.id);
            out.writeUTF(limit(c.title));
            out.writeUTF(limit(c.slug));
            out.writeByte(c.visibility);
            out.writeInt(c.contents);
            out.writeLong(c.updated);
            out.writeBoolean(c.found);
        }
        out.close();
        return bytes.toByteArray();
    }

    /** The list from encode(), or null if there is none or it is unreadable. */
    public static ChannelList decode(byte[] data) {
        if (data == null) {
            return null;
        }
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
            int version = in.readByte();
            if (version < 1 || version > VERSION) {
                return null;
            }
            long synced = in.readLong();
            int count = in.readInt();
            // No entry is shorter than 25 bytes.
            if (count < 0 || count > data.length / 25) {
                return null;
            }
            Channel[] channels = new Channel[count];
            for (int i = 0; i < count; i++) {
                long id = in.readLong();
                String title = in.readUTF();
                String slug = in.readUTF();
                int visibility = in.readByte();
                int contents = in.readInt();
                long updated = in.readLong();
                Channel c = new Channel(id, title, slug, visibility, contents, updated);
                channels[i] = version >= 2 && in.readBoolean() ? c.asFound() : c;
            }
            return new ChannelList(synced, channels);
        } catch (IOException e) {
            return null;
        }
    }

    private static String limit(String s) {
        return s.length() <= MAX_TEXT ? s : s.substring(0, MAX_TEXT);
    }
}
