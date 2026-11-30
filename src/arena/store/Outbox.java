package arena.store;

import java.io.IOException;
import java.util.Hashtable;
import java.util.Vector;

/**
 * The captured blocks not yet on Are.na. Every change is stored at once, as the
 * app can be closed without warning. Safe to use from several threads.
 */
public final class Outbox {
    private final BlobStore items;
    private final BlobStore media;
    /* Item objects, oldest first. */
    private final Vector list = new Vector();

    /**
     * @param items where the items are described
     * @param media where their photos and recordings are
     */
    public Outbox(BlobStore items, BlobStore media) {
        this.items = items;
        this.media = media;
    }

    /** Reads what was saved. Call once, before anything else. */
    public synchronized void load() throws IOException {
        list.removeAllElements();
        int[] ids = items.ids();
        sort(ids);
        Hashtable used = new Hashtable();
        boolean allRead = true;
        for (int i = 0; i < ids.length; i++) {
            Item item = Item.decode(ids[i], items.get(ids[i]));
            if (item != null) {
                list.addElement(item);
                used.put(new Integer(item.media), item);
            } else {
                allRead = false;
            }
        }
        if (!allRead) {
            // Any of these may belong to what could not be read, so all stay.
            return;
        }
        // Left behind by an exit between two writes.
        int[] photos = media.ids();
        for (int i = 0; i < photos.length; i++) {
            if (!used.containsKey(new Integer(photos[i]))) {
                media.delete(photos[i]);
            }
        }
    }

    /**
     * Keeps a new note or photo as a draft.
     *
     * @param photo the picture, or null for a note
     */
    public synchronized Item add(String mark, long now, String text, byte[] photo)
            throws IOException {
        Item item = draft(photo != null ? Item.PHOTO : Item.NOTE, mark, now);
        item.text = text;
        return keep(item, photo);
    }

    /** Keeps a new recording as a draft. */
    public synchronized Item addVoice(String mark, long now, byte[] wav) throws IOException {
        return keep(draft(Item.VOICE, mark, now), wav);
    }

    /**
     * Keeps a draft for a file, which stays where it is.
     *
     * @param turn quarters clockwise to turn it when it is sent
     */
    public synchronized Item addFile(String mark, long now, String url, int size, int turn)
            throws IOException {
        Item item = draft(Item.FILE, mark, now);
        item.file = url;
        item.size = size;
        item.turn = turn;
        return keep(item, null);
    }

    private static Item draft(int kind, String mark, long now) {
        Item item = new Item();
        item.kind = kind;
        item.mark = mark;
        item.created = now;
        return item;
    }

    /* Stores a new item with its photo or recording, or neither. */
    private Item keep(Item item, byte[] bytes) throws IOException {
        if (bytes != null) {
            item.media = media.add(bytes);
            item.size = bytes.length;
        }
        boolean stored = false;
        try {
            item.id = items.add(item.encode());
            stored = true;
        } finally {
            if (!stored && item.media != 0) {
                media.delete(item.media);
            }
        }
        list.addElement(item);
        return item;
    }

    /** Stores changes made to an item. Ignored once it has been removed. */
    public synchronized void save(Item item) throws IOException {
        if (!item.removed) {
            items.set(item.id, item.encode());
        }
    }

    /** Puts an item in line to be sent to these channels. */
    public synchronized void queue(Item item, long[] channels) throws IOException {
        long[] copy = new long[channels.length];
        System.arraycopy(channels, 0, copy, 0, channels.length);
        item.channels = copy;
        retry(item);
    }

    /** Puts a failed or waiting item in line again. */
    public synchronized void retry(Item item) throws IOException {
        item.state = Item.QUEUED;
        item.attempts = 0;
        item.problem = "";
        save(item);
    }

    public synchronized void remove(Item item) throws IOException {
        if (item.removed) {
            return;
        }
        // The description goes first: what is left without one is cleared up later.
        items.delete(item.id);
        item.removed = true;
        list.removeElement(item);
        if (item.media != 0) {
            media.delete(item.media);
        }
    }

    /** The bytes of a photo or recording. */
    public synchronized byte[] media(Item item) throws IOException {
        if (item.removed || item.media == 0) {
            throw new IOException("It is no longer stored");
        }
        return media.get(item.media);
    }

    /** The items, newest first. */
    public synchronized Item[] all() {
        Item[] all = new Item[list.size()];
        for (int i = 0; i < all.length; i++) {
            all[i] = (Item) list.elementAt(all.length - 1 - i);
        }
        return all;
    }

    public synchronized int count(int state) {
        int n = 0;
        for (int i = 0; i < list.size(); i++) {
            if (((Item) list.elementAt(i)).state == state) {
                n++;
            }
        }
        return n;
    }

    /**
     * The queued item to send next: of those tried the fewest times, the
     * oldest. One that keeps failing so does not hold up the others.
     */
    public synchronized Item next() {
        Item best = null;
        for (int i = 0; i < list.size(); i++) {
            Item item = (Item) list.elementAt(i);
            if (item.state == Item.QUEUED
                    && (best == null || item.attempts < best.attempts)) {
                best = item;
            }
        }
        return best;
    }

    /* Insertion sort; the numbers nearly always arrive in order. */
    private static void sort(int[] ids) {
        for (int i = 1; i < ids.length; i++) {
            int id = ids[i];
            int j = i;
            while (j > 0 && ids[j - 1] > id) {
                ids[j] = ids[j - 1];
                j--;
            }
            ids[j] = id;
        }
    }
}
