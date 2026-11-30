package arena.emutest;

import arena.app.Editor;

/** Stands in for the text editor; the test does the typing. */
final class FakeEditor implements Editor {
    String title;
    private String text;
    private Listener listener;

    public synchronized void edit(String title, String text, String done, Listener listener) {
        this.title = title;
        this.text = text;
        this.listener = listener;
    }

    public synchronized String current() {
        return listener == null ? null : text;
    }

    synchronized boolean isOpen() {
        return listener != null;
    }

    /** What is in the editor now. */
    synchronized void type(String typed) {
        text = typed;
    }

    void done() {
        close().entered(text);
    }

    void back() {
        close().cancelled(text);
    }

    private synchronized Listener close() {
        Listener open = listener;
        listener = null;
        return open;
    }
}
