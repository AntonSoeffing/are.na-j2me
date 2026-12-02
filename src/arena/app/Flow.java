package arena.app;

import arena.api.ArenaApi;
import arena.api.Channel;
import arena.api.Entry;
import arena.capture.CameraFactory;
import arena.capture.Sound;
import arena.files.Gallery;
import arena.files.Picture;
import arena.store.ChannelList;
import arena.store.Item;
import arena.sync.Feed;
import arena.ui.Screen;
import arena.ui.Ui;
import java.io.IOException;
import java.util.Timer;
import java.util.TimerTask;
import javax.microedition.lcdui.Image;

/** The way from a capture to the outbox: which screen or editor comes next. */
public final class Flow {
    /* How often a note being typed is saved. */
    private static final long AUTOSAVE = 3000;
    /* The camera and animations stop after this long without a key. */
    private static final int IDLE_LIMIT = 2 * 60 * 1000;

    public final App app;
    public final Ui ui;
    private final Editor editor;
    private final CameraFactory cameras;
    final Sound sound;
    final Gallery gallery;

    /* Set while a new note is being typed. */
    private Timer autosave;
    private int idleLimit = IDLE_LIMIT;

    public Flow(App app, Ui ui, Editor editor, CameraFactory cameras, Sound sound,
            Gallery gallery) {
        this.app = app;
        this.ui = ui;
        this.editor = editor;
        this.cameras = cameras;
        this.sound = sound;
        this.gallery = gallery;
        ui.setCameraAction(new Runnable() {
            public void run() {
                camera();
            }
        });
        Runnable room = new Runnable() {
            public void run() {
                makeRoom();
            }
        };
        app.pages.setLowMemory(room);
        app.pictures.setLowMemory(room);
        app.uploader.setLowMemory(room);
    }

    /**
     * Frees the memory held by what can be had again: pictures fetched lately
     * and those of the screens under the one on top.
     */
    public void makeRoom() {
        app.cache.releaseMemory();
        ui.shed();
        System.gc();
    }

    /** Previews.decode(), tried once more with room made if memory runs out. */
    Image decode(byte[] file, int width, int height) throws IOException {
        try {
            return Previews.decode(file, width, height, 0);
        } catch (OutOfMemoryError e) {
            makeRoom();
            return Previews.decode(file, width, height, 0);
        }
    }

    /** Milliseconds without a key after which what drains the battery stops. */
    int idleLimit() {
        return idleLimit;
    }

    /** Another limit than the usual two minutes, for tests. */
    public void setIdleLimit(int milliseconds) {
        idleLimit = milliseconds;
    }

    /** Opens the viewfinder. */
    public void camera() {
        if (!(ui.top() instanceof CameraScreen)) {
            ui.push(new CameraScreen(this, cameras));
        }
    }

    /** Opens the voice recorder. */
    public void voice() {
        ui.push(new VoiceScreen(this));
    }

    /** Opens the list of pictures on the phone. */
    public void gallery() {
        ui.push(new GalleryScreen(this));
    }

    /** Opens a channel's contents. */
    void browse(Channel channel) {
        ui.push(new ContentsScreen(this, Feed.ofChannel(app.tokens(), channel.id, app.cache),
                channel.title));
    }

    /**
     * Asks for words and looks for them among the blocks.
     *
     * @param scope ArenaApi.MINE, NETWORK or ALL
     */
    void searchBlocks(final int scope) {
        String title = scope == ArenaApi.MINE ? "Search my blocks"
                : scope == ArenaApi.NETWORK ? "Search the network" : "Search all blocks";
        ask(title, "", new Asked() {
            public void words(String query) {
                ui.push(new ContentsScreen(Flow.this,
                        Feed.search(app.tokens(), query, scope, false), query));
            }
        });
    }

    /**
     * Chooses the channels of a block that is on Are.na already.
     *
     * @param from the channel it was listed in, or 0
     */
    void connect(Entry block, long from) {
        app.uploader.warm();
        ui.push(new PickerScreen(this, block, from));
    }

    /**
     * @param from the channel the block was listed in, or 0
     * @return false if it could not be kept
     */
    boolean apply(Entry block, long from, long[] added, long[] removed) {
        long[] known = new long[removed.length];
        for (int i = 0; i < removed.length; i++) {
            known[i] = removed[i] == from ? block.connection : 0;
        }
        try {
            app.connect(block, added, removed, known);
            return true;
        } catch (IOException e) {
            problem("Not queued", e);
            return false;
        }
    }

    /** @return false if there is no last send to repeat */
    boolean connectAsLast(Entry block) {
        long[] last = lastChannels();
        if (last.length == 0) {
            return false;
        }
        apply(block, 0, last, new long[0]);
        return true;
    }

    /* Opens an editor for some words to search for. */
    void ask(String title, String text, final Asked then) {
        editor.edit(title, text, "Search", new Editor.Listener() {
            public void entered(String words) {
                if (words.trim().length() > 0) {
                    then.words(words.trim());
                }
                ui.repaint();
            }

            public void cancelled(String words) {
            }
        });
    }

    interface Asked {
        void words(String words);
    }

    /* A new capture is looked at before it is sent or thrown away. */
    void taken(Screen viewfinder, Item item) {
        app.uploader.warm();
        ui.replace(viewfinder, new PhotoReviewScreen(this, item, ReviewScreen.CAPTURED));
    }

    void recorded(Screen recorder, Item item) {
        app.uploader.warm();
        ui.replace(recorder, new VoiceReviewScreen(this, item, ReviewScreen.CAPTURED));
    }

    /** Chooses channels for pictures from the gallery. Going back drops them. */
    void choosePictures(Picture[] pictures) {
        final Item[] items = drafts(pictures);
        if (items == null) {
            return;
        }
        app.uploader.warm();
        ui.push(new PickerScreen(this, items, new Runnable() {
            public void run() {
                drop(items);
            }
        }));
    }

    /** @return false if there is no last send to repeat */
    boolean sendPicturesAsLast(Picture[] pictures) {
        if (lastChannels().length == 0) {
            return false;
        }
        Item[] items = drafts(pictures);
        if (items != null) {
            sendAsLast(items);
        }
        return true;
    }

    /* A draft for each file, in the order given, or null if one cannot be kept. */
    private Item[] drafts(Picture[] pictures) {
        Item[] items = new Item[pictures.length];
        try {
            for (int i = 0; i < pictures.length; i++) {
                items[i] = app.addFile(pictures[i].url, pictures[i].size, pictures[i].turn);
            }
            return items;
        } catch (IOException e) {
            drop(items);
            problem("Not saved", e);
            return null;
        }
    }

    private void drop(Item[] items) {
        for (int i = 0; i < items.length; i++) {
            if (items[i] != null && items[i].state == Item.DRAFT) {
                app.delete(items[i]);
            }
        }
    }

    void retake(Screen review, Item item) {
        app.delete(item);
        ui.replace(review, new CameraScreen(this, cameras));
    }

    void recordAgain(Screen review, Item item) {
        app.delete(item);
        ui.replace(review, new VoiceScreen(this));
    }

    void show(Item item) {
        ui.push(item.kind == Item.VOICE
                ? (Screen) new VoiceReviewScreen(this, item, ReviewScreen.STORED)
                : new PhotoReviewScreen(this, item, ReviewScreen.STORED));
    }

    /**
     * Opens the editor for a new note, with what was left unfinished. The app
     * can be closed while typing, so the text is saved as it grows.
     */
    public void writeNote() {
        final String draft = app.noteDraft();
        synchronized (this) {
            stopAutosave();
            autosave = new Timer();
            autosave.schedule(new TimerTask() {
                private String saved = draft;

                public void run() {
                    synchronized (Flow.this) {
                        String text = editor.current();
                        if (autosave != null && text != null && !text.equals(saved)) {
                            saved = text;
                            app.keepNoteDraft(text);
                        }
                    }
                }
            }, AUTOSAVE, AUTOSAVE);
        }
        editor.edit("Note", draft, "Done", new Editor.Listener() {
            public void entered(String text) {
                synchronized (Flow.this) {
                    stopAutosave();
                }
                if (text.trim().length() == 0) {
                    app.keepNoteDraft("");
                    return;
                }
                try {
                    Item item = app.addNote(text);
                    app.keepNoteDraft("");
                    app.uploader.warm();
                    chooseForNote(item);
                } catch (IOException e) {
                    app.keepNoteDraft(text);
                    problem("Note not saved", e);
                }
            }

            public void cancelled(String text) {
                synchronized (Flow.this) {
                    stopAutosave();
                }
                app.keepNoteDraft(text.trim().length() == 0 ? "" : text);
            }
        });
    }

    /** Changes the text of a note already in the outbox. */
    void editNote(final Item item, final boolean thenChoose) {
        editor.edit("Note", item.text, "Done", new Editor.Listener() {
            public void entered(String text) {
                if (text.trim().length() == 0) {
                    return;
                }
                change(item, text, item.title, item.description);
                if (thenChoose) {
                    chooseForNote(item);
                }
            }

            public void cancelled(String text) {
            }
        });
    }

    /* Going back from the channels of a note leads to its text again. */
    private void chooseForNote(final Item item) {
        choose(item, new Runnable() {
            public void run() {
                editNote(item, true);
            }
        });
    }

    /**
     * @param back what going back does besides closing the picker, or null
     */
    void choose(Item item, Runnable back) {
        ui.push(new PickerScreen(this, new Item[] {item}, back));
    }

    /** Sends and returns to the first screen. */
    void send(Item[] items, long[] channels) {
        for (int i = 0; i < items.length; i++) {
            // It can have started on its way while the channels were being chosen.
            if (items[i].removed || items[i].maybeSent || app.uploader.sending() == items[i]) {
                ui.popToRoot();
                ui.push(new MessageScreen("Not changed", "This capture is already being sent."));
                return;
            }
        }
        try {
            app.send(items, channels);
            ui.popToRoot();
        } catch (IOException e) {
            problem("Not queued", e);
        }
    }

    /** The channels of the last send that still exist. */
    long[] lastChannels() {
        long[] last = app.recents().last;
        ChannelList list = app.channels();
        if (list == null) {
            return last;
        }
        long[] found = new long[last.length];
        int n = 0;
        for (int i = 0; i < last.length; i++) {
            for (int j = 0; j < list.size(); j++) {
                Channel c = list.get(j);
                if (c.id == last[i]) {
                    found[n++] = last[i];
                    break;
                }
            }
        }
        long[] kept = new long[n];
        System.arraycopy(found, 0, kept, 0, n);
        return kept;
    }

    /** @return false if there is no last send to repeat */
    boolean sendAsLast(Item[] items) {
        long[] last = lastChannels();
        if (last.length == 0) {
            return false;
        }
        send(items, last);
        return true;
    }

    /** Asks for a title, then a description. Going back keeps what was there. */
    void editTitle(final Item item) {
        editor.edit("Title", item.title, "Next", new Editor.Listener() {
            public void entered(String title) {
                change(item, item.text, title.trim(), item.description);
                editor.edit("Description", item.description, "Done", new Editor.Listener() {
                    public void entered(String description) {
                        change(item, item.text, item.title, description.trim());
                    }

                    public void cancelled(String description) {
                    }
                });
            }

            public void cancelled(String title) {
            }
        });
    }

    /** Asks for a name and visibility, makes the channel and marks it. */
    void newChannel(final PickerScreen picker) {
        editor.edit("Channel name", "", "Next", new Editor.Listener() {
            public void entered(String text) {
                String title = text.trim();
                if (title.length() > 0) {
                    ui.push(new VisibilityScreen(Flow.this, picker, title));
                }
            }

            public void cancelled(String text) {
            }
        });
    }

    /** Saves a note still being typed. Call before the app closes. */
    public synchronized void saveEdit() {
        if (autosave != null) {
            String text = editor.current();
            if (text != null) {
                app.keepNoteDraft(text);
            }
            stopAutosave();
        }
    }

    private void change(Item item, String text, String title, String description) {
        try {
            synchronized (app.outbox) {
                item.text = text;
                item.title = title;
                item.description = description;
                app.outbox.save(item);
            }
        } catch (IOException e) {
            problem("Not saved", e);
        }
        ui.repaint();
    }

    private void problem(String title, IOException e) {
        ui.push(new MessageScreen(title, e.getMessage() == null ? e.toString() : e.getMessage()));
    }

    private void stopAutosave() {
        if (autosave != null) {
            autosave.cancel();
            autosave = null;
        }
    }
}
