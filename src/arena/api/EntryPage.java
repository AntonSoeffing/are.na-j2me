package arena.api;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Vector;

/** One page of a channel's contents or of search results. */
public final class EntryPage {
    private static final int VERSION = 1;
    private static final int MOST = 200;

    /** Entry objects, in the server's order. */
    public final Vector entries = new Vector();
    public boolean hasMore;
    /** Entries in all pages together. */
    public int total;
    /** When it was fetched, in System.currentTimeMillis() time; 0 if unsaid. */
    public long fetched;

    /** Whether both show the same, however long ago they were fetched. */
    public boolean sameAs(EntryPage other) throws IOException {
        long mine = fetched;
        long theirs = other.fetched;
        fetched = 0;
        other.fetched = 0;
        byte[] a = encode();
        byte[] b = other.encode();
        fetched = mine;
        other.fetched = theirs;
        if (a.length != b.length) {
            return false;
        }
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) {
                return false;
            }
        }
        return true;
    }

    /** The page as it is cached. */
    public byte[] encode() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(VERSION);
        out.writeLong(fetched);
        out.writeBoolean(hasMore);
        out.writeInt(total);
        out.writeInt(entries.size());
        for (int i = 0; i < entries.size(); i++) {
            Entry e = (Entry) entries.elementAt(i);
            out.writeLong(e.id);
            out.writeByte(e.kind);
            out.writeUTF(e.title);
            out.writeUTF(e.text);
            out.writeUTF(e.description);
            out.writeUTF(e.source);
            out.writeUTF(e.picture);
            out.writeUTF(e.filename);
            out.writeLong(e.fileSize);
            out.writeUTF(e.author);
            out.writeLong(e.created);
            out.writeLong(e.connection);
            if (e.kind == Entry.CHANNEL) {
                out.writeUTF(e.channel.slug);
                out.writeByte(e.channel.visibility);
                out.writeInt(e.channel.contents);
                out.writeLong(e.channel.updated);
            }
        }
        out.close();
        return bytes.toByteArray();
    }

    /** The page from encode(), or null if this is not one. */
    public static EntryPage decode(byte[] data) {
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(data));
            if (in.readByte() != VERSION) {
                return null;
            }
            EntryPage page = new EntryPage();
            page.fetched = in.readLong();
            page.hasMore = in.readBoolean();
            page.total = in.readInt();
            int count = in.readInt();
            if (count < 0 || count > MOST) {
                return null;
            }
            for (int i = 0; i < count; i++) {
                Entry e = new Entry();
                e.id = in.readLong();
                e.kind = in.readByte();
                e.title = in.readUTF();
                e.text = in.readUTF();
                e.description = in.readUTF();
                e.source = in.readUTF();
                e.picture = in.readUTF();
                e.filename = in.readUTF();
                e.fileSize = in.readLong();
                e.author = in.readUTF();
                e.created = in.readLong();
                e.connection = in.readLong();
                if (e.kind < Entry.TEXT || e.kind > Entry.CHANNEL) {
                    return null;
                }
                if (e.kind == Entry.CHANNEL) {
                    String slug = in.readUTF();
                    int visibility = in.readByte();
                    int contents = in.readInt();
                    e.channel = new Channel(e.id, e.title, slug, visibility, contents,
                            in.readLong());
                }
                page.entries.addElement(e);
            }
            return page;
        } catch (IOException e) {
            return null;
        }
    }
}
