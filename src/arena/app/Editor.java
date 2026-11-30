package arena.app;

/** Typing text, with whatever the phone offers for it. */
public interface Editor {
    interface Listener {
        /** The user finished; the editor has closed. */
        void entered(String text);

        /** The user went back; the editor has closed. */
        void cancelled(String text);
    }

    /**
     * Opens an editor over the app.
     *
     * @param done what the key that finishes is called
     */
    void edit(String title, String text, String done, Listener listener);

    /** The text being edited, or null if no editor is open. */
    String current();
}
