package arena.app;

import arena.api.Channel;
import arena.capture.CameraFactory;
import arena.store.ChannelList;
import arena.store.Item;
import arena.ui.Screen;
import arena.ui.Ui;
import java.io.IOException;
import java.util.Timer;
import java.util.TimerTask;

/** The way from a capture to the outbox: which screen or editor comes next. */
public final class Flow {
    /* How often a note being typed is saved. */
    private static final long AUTOSAVE = 3000;

    public final App app;
    public final Ui ui;
    private final Editor editor;
    private final CameraFactory cameras;

    /* Set while a new note is being typed. */
    private Timer autosave;

    public Flow(App app, Ui ui, Editor editor, CameraFactory cameras) {
        this.app = app;
        this.ui = ui;
        this.editor = editor;
        this.cameras = cameras;
        ui.setCameraAction(new Runnable() {
            public void run() {
                camera();
            }
        });
    }

    /** Opens the viewfinder. */
    public void camera() {
        if (!(ui.top() instanceof CameraScreen)) {
            ui.push(new CameraScreen(this, cameras));
        }
    }

    /* A new photo is looked at before it is sent or thrown away. */
    void taken(Screen viewfinder, Item item) {
        app.uploader.warm();
        ui.replace(viewfinder, new ReviewScreen(this, item, true));
    }

    void retake(Screen review, Item item) {
        app.delete(item);
        ui.replace(review, new CameraScreen(this, cameras));
    }

    void show(Item photo) {
        ui.push(new ReviewScreen(this, photo, false));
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
        ui.push(new PickerScreen(this, item, back));
    }

    /** Sends and returns to the first screen. */
    void send(Item item, long[] channels) {
        // It can have started on its way while the channels were being chosen.
        if (item.removed || item.maybeSent || app.uploader.sending() == item) {
            ui.popToRoot();
            ui.push(new MessageScreen("Not changed", "This capture is already being sent."));
            return;
        }
        try {
            app.send(item, channels);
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
    boolean sendAsLast(Item item) {
        long[] last = lastChannels();
        if (last.length == 0) {
            return false;
        }
        send(item, last);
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
