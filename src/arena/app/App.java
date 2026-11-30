package arena.app;

import arena.api.ArenaApi;
import arena.api.Channel;
import arena.api.User;
import arena.files.PhoneFiles;
import arena.media.Wav;
import arena.net.Dialer;
import arena.net.HttpClient;
import arena.net.HttpStatusException;
import arena.store.Account;
import arena.store.ChannelList;
import arena.store.Entropy;
import arena.store.Item;
import arena.store.Outbox;
import arena.store.Recents;
import arena.store.Records;
import arena.store.RmsBlobStore;
import arena.store.SeedStore;
import arena.store.TokenFile;
import arena.sync.ChannelCreation;
import arena.sync.ChannelSync;
import arena.sync.Uploader;
import arena.tls.CertificateCache;
import arena.tls.ServerCheckException;
import arena.ui.Ui;
import java.io.IOException;
import java.util.Timer;
import java.util.TimerTask;

/**
 * The app's state and what can be done with it; the screens only show it.
 * Network work runs on its own thread, so everything here is synchronized or
 * safe to call from any thread.
 */
public final class App implements Ui.KeyListener {
    public static final String ACCOUNT_STORE = "account";
    public static final String CHANNEL_STORE = "channels";
    public static final String CERTIFICATE_STORE = "certificates";
    public static final String OUTBOX_STORE = "outbox";
    public static final String PHOTO_STORE = "photos";
    public static final String RECENT_STORE = "recent";
    public static final String SETTINGS_STORE = "settings";
    public static final String NOTE_STORE = "note";

    /** The photo sizes on offer, width and height. */
    private static final int[][] PHOTO_SIZES = {{640, 480}, {1280, 960}, {1600, 1200}};
    private static final String HEX = "0123456789abcdef";

    private static final int RETRY_DELAY = 1000;
    /** How long it is said that something has been sent. */
    public static final int SENT_SHOWN = 5000;

    public final Entropy entropy;
    public final Outbox outbox;
    public final Uploader uploader;
    private final CertificateCache certificates;
    private final Dialer dialer;
    private final String deviceKey;

    private Runnable listener;
    private Account account;
    private ChannelList channels;
    private Refresh refresh;
    /* Why the last thing failed, until something succeeds. */
    private String problem;
    private Recents recents = Recents.none();
    /* An index into PHOTO_SIZES; the largest until another is chosen. */
    private int photoSize = PHOTO_SIZES.length - 1;
    /* Whether recordings keep all 16 bits; compressed until chosen otherwise. */
    private boolean fullVoice;
    /* Redraws when "sent" is due to go, and the sending it was last set for. */
    private Timer timer;
    private long timed;

    /**
     * @param certificates the cache the dialer's server check uses
     * @param deviceKey    something particular to this phone; may be empty
     */
    public App(Entropy entropy, CertificateCache certificates, Dialer dialer, String deviceKey) {
        this.entropy = entropy;
        this.certificates = certificates;
        this.dialer = dialer;
        this.deviceKey = deviceKey;
        outbox = new Outbox(new RmsBlobStore(OUTBOX_STORE), new RmsBlobStore(PHOTO_STORE));
        uploader = new Uploader(outbox, dialer, new Uploader.Source() {
            public String token() {
                return uploadToken();
            }
        }, RETRY_DELAY);
        uploader.setFiles(new PhoneFiles());
        uploader.setListener(new Runnable() {
            public void run() {
                changed();
                expireSent();
            }
        });
    }

    /** Whom to tell when something shown on screen may have changed. */
    public void setListener(Runnable listener) {
        this.listener = listener;
    }

    /** Reads what was saved. Call once, before anything else. */
    public synchronized void load() {
        try {
            SeedStore.load(entropy);
            certificates.restore(Records.read(CERTIFICATE_STORE));
            account = Account.decode(Records.read(ACCOUNT_STORE), deviceKey);
            if (account != null) {
                channels = ChannelList.decode(Records.read(CHANNEL_STORE));
            }
            recents = Recents.decode(Records.read(RECENT_STORE));
            byte[] settings = Records.read(SETTINGS_STORE);
            if (settings != null && settings.length > 0 && settings[0] >= 0
                    && settings[0] < PHOTO_SIZES.length) {
                photoSize = settings[0];
            }
            // Saved before 0.4.3, the settings end after the photo size.
            fullVoice = settings != null && settings.length > 1 && settings[1] == 1;
            outbox.load();
        } catch (Exception e) {
            problem = "Storage error: " + e;
        }
    }

    /** Starts whatever is waiting to be done on the network. */
    public void startWork() {
        refreshIfStale();
        sendQueued();
    }

    /** Refreshes the channel list if there is none or it is old. */
    public synchronized void refreshIfStale() {
        if (account != null && entropy.isReady()
                && (channels == null || channels.isStale(System.currentTimeMillis()))) {
            refresh();
        }
    }

    /** Fetches the channel list in the background. */
    public synchronized void refresh() {
        if (account == null || refresh != null) {
            return;
        }
        // The token is only sent once the random numbers behind TLS are sound.
        if (!entropy.isReady()) {
            problem = "Press more keys first";
        } else {
            problem = null;
            refresh = new Refresh(account);
            new Thread(refresh).start();
        }
        changed();
    }

    public void stopRefresh() {
        synchronized (this) {
            if (refresh == null) {
                return;
            }
            refresh.http.abort();
            refresh = null;
            problem = "Stopped";
        }
        changed();
    }

    public synchronized boolean isRefreshing() {
        return refresh != null;
    }

    /** Null until a token has been imported. */
    public synchronized Account account() {
        return account;
    }

    /** Null until a list has been fetched. */
    public synchronized ChannelList channels() {
        return channels;
    }

    public synchronized Recents recents() {
        return recents;
    }

    /** Keeps a note as a draft in the outbox. */
    public Item addNote(String text) throws IOException {
        return outbox.add(newMark(), System.currentTimeMillis(), text, null);
    }

    /** Keeps a photo as a draft in the outbox. */
    public Item addPhoto(byte[] jpeg) throws IOException {
        return outbox.add(newMark(), System.currentTimeMillis(), "", jpeg);
    }

    /**
     * Keeps a recording as a draft in the outbox, compressed unless full quality
     * is chosen.
     */
    public Item addVoice(byte[] wav) throws IOException {
        return outbox.addVoice(newMark(), System.currentTimeMillis(),
                isFullVoice() ? wav : Wav.compress(wav));
    }

    /** Keeps a draft in the outbox for a picture file on the phone. */
    public Item addFile(String url, int size, int turn) throws IOException {
        return outbox.addFile(newMark(), System.currentTimeMillis(), url, size, turn);
    }

    /** Puts items in line for these channels and starts sending. */
    public void send(Item[] items, long[] channelIds) throws IOException {
        for (int i = 0; i < items.length; i++) {
            outbox.queue(items[i], channelIds);
        }
        synchronized (this) {
            recents = recents.after(channelIds);
            try {
                Records.write(RECENT_STORE, recents.encode());
            } catch (Exception ignored) {
                // The items are safe; only the shortcut is lost.
            }
        }
        uploader.kick();
        changed();
    }

    public void delete(Item item) {
        try {
            outbox.remove(item);
        } catch (IOException e) {
            report(e.getMessage());
        }
        changed();
    }

    public ChannelCreation newChannel(String title, int visibility) {
        return new ChannelCreation(title, visibility, newMark());
    }

    /** A connection for one try at making a channel; abort() cancels it. */
    public HttpClient newApiClient() {
        return new HttpClient(ArenaApi.HOST, dialer, RETRY_DELAY);
    }

    /**
     * Makes the channel, waiting for the server. The result is added to the
     * stored list and counts as recently used.
     *
     * @throws IOException with a message for the user
     */
    public Channel create(ChannelCreation creation, HttpClient http) throws IOException {
        Account owner = account();
        // The token is only sent once the random numbers behind TLS are sound.
        if (owner == null || !entropy.isReady()) {
            throw new IOException("Not set up yet");
        }
        Channel made;
        try {
            made = creation.run(http, owner.token, owner.userId);
        } catch (Throwable e) {
            throw new IOException(describe(e));
        } finally {
            http.close();
            saveCertificates();
        }
        // A fetch under way may have passed the new channel by, so it starts again.
        boolean fetching = isRefreshing();
        if (fetching) {
            stopRefresh();
        }
        synchronized (this) {
            if (account == null || !account.token.equals(owner.token)) {
                throw new IOException("The account has changed");
            }
            if (channels != null) {
                channels = channels.with(made);
                recents = recents.touched(made.id);
                try {
                    Records.write(CHANNEL_STORE, channels.encode());
                    Records.write(RECENT_STORE, recents.encode());
                } catch (Exception e) {
                    // The channel exists; the next fetch brings it back.
                    problem = "Could not store the channel list";
                }
            }
        }
        if (fetching) {
            refresh();
        }
        changed();
        // The network works, so this is a good time.
        sendQueued();
        return made;
    }

    /** The unfinished note from last time; empty if there is none. */
    public String noteDraft() {
        try {
            byte[] stored = Records.read(NOTE_STORE);
            return stored == null ? "" : new String(stored, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    public void keepNoteDraft(String text) {
        try {
            if (text.length() == 0) {
                Records.delete(NOTE_STORE);
            } else {
                Records.write(NOTE_STORE, text.getBytes("UTF-8"));
            }
        } catch (Exception e) {
            report("Could not keep the note");
        }
    }

    public synchronized int photoWidth() {
        return PHOTO_SIZES[photoSize][0];
    }

    public synchronized int photoHeight() {
        return PHOTO_SIZES[photoSize][1];
    }

    public synchronized void nextPhotoSize() {
        photoSize = (photoSize + 1) % PHOTO_SIZES.length;
        saveSettings();
    }

    /** Whether recordings keep all 16 bits, at twice the size. */
    public synchronized boolean isFullVoice() {
        return fullVoice;
    }

    public synchronized void toggleVoiceQuality() {
        fullVoice = !fullVoice;
        saveSettings();
    }

    /* Call while synchronized. */
    private void saveSettings() {
        try {
            Records.write(SETTINGS_STORE,
                    new byte[] {(byte) photoSize, (byte) (fullVoice ? 1 : 0)});
        } catch (Exception e) {
            problem = "Could not save the setting";
        }
    }

    /** Whether something has been sent a moment ago. */
    public boolean justSent() {
        return uploader.sentCount() > 0
                && System.currentTimeMillis() - uploader.sentAt() < SENT_SHOWN;
    }

    /**
     * A few words about what is still to be sent, for a title bar, or null if
     * there is nothing. That something has gone is not said here: on a screen
     * for a new capture it would seem to be about that one.
     */
    public String sendBadge() {
        if (uploader.sending() != null) {
            int percent = uploader.percent();
            return percent < 0 ? "sending" : "sending " + percent + "%";
        }
        int queued = outbox.count(Item.QUEUED);
        if (queued > 0) {
            return queued + " queued";
        }
        int failed = outbox.count(Item.FAILED);
        return failed > 0 ? failed + " failed" : null;
    }

    /** One line about the outbox. */
    public String sendStatus() {
        Item current = uploader.sending();
        if (current != null) {
            int percent = uploader.percent();
            return percent < 0 ? "Sending..." : "Uploading " + percent + "%";
        }
        int queued = outbox.count(Item.QUEUED);
        int failed = outbox.count(Item.FAILED);
        int drafts = outbox.count(Item.DRAFT);
        if (queued > 0) {
            if (!entropy.isReady()) {
                return "Press more keys to send";
            }
            if (account() == null) {
                return "No token, so nothing is sent";
            }
            String why = uploader.problem();
            if (why == null) {
                return queued + " waiting to be sent";
            }
            int seconds = uploader.retryIn();
            return seconds > 0 ? why + ". Again in " + seconds + " s." : why;
        }
        StringBuffer s = new StringBuffer();
        if (failed > 0) {
            s.append(failed).append(" failed");
        }
        if (drafts > 0) {
            s.append(s.length() > 0 ? ", " : "").append(drafts)
                    .append(drafts == 1 ? " draft" : " drafts");
        }
        if (s.length() == 0 && justSent()) {
            s.append("Sent");
        }
        return s.toString();
    }

    /** One line about the channel list: progress, trouble or age. */
    public synchronized String status() {
        if (refresh != null) {
            return refresh.progress;
        }
        if (problem != null) {
            return problem;
        }
        if (channels != null) {
            return channels.size() + " channels, "
                    + age(System.currentTimeMillis() - channels.synced);
        }
        return account == null ? "No token yet" : "No channels yet";
    }

    /**
     * Takes the token from the token file. May wait on a permission prompt, so
     * call it from a thread of its own.
     *
     * @return the file's URL, so that it can be deleted
     * @throws IOException with a message for the user
     */
    public String importToken() throws IOException {
        if (!entropy.isReady()) {
            throw new IOException("Press more keys first");
        }
        TokenFile file = TokenFile.find();
        if (file == null) {
            throw new IOException("No " + TokenFile.NAME + " found on the phone");
        }
        String token = Account.parseToken(file.contents);
        if (token == null) {
            throw new IOException(TokenFile.NAME + " does not hold a token");
        }
        stopRefresh();
        uploader.stop();
        synchronized (this) {
            try {
                Records.delete(CHANNEL_STORE);
                Account imported = new Account(token, 0, "");
                save(imported);
                account = imported;
                channels = null;
                problem = null;
            } catch (Exception e) {
                throw new IOException("Could not store the token: " + e);
            }
        }
        sendQueued();
        changed();
        return file.url;
    }

    /** Removes the token and everything fetched with it. */
    public void forget() {
        stopRefresh();
        uploader.stop();
        synchronized (this) {
            account = null;
            channels = null;
            problem = null;
            try {
                Records.delete(ACCOUNT_STORE);
                Records.delete(CHANNEL_STORE);
            } catch (Exception e) {
                problem = "Could not remove the token: " + e;
            }
        }
        changed();
    }

    /** Every key press goes into the random pool. */
    public void rawKey(int code) {
        boolean ready = entropy.isReady();
        entropy.keyPressed(code);
        if (!ready && entropy.isReady()) {
            // The app can be closed without warning, so keep this at once.
            saveSeed();
            startWork();
        }
    }

    /** Saves what should outlive this run. */
    public void shutdown() {
        synchronized (this) {
            if (timer != null) {
                timer.cancel();
                timer = null;
            }
        }
        stopRefresh();
        uploader.stop();
        saveSeed();
        saveCertificates();
    }

    private synchronized void expireSent() {
        long at = uploader.sentAt();
        if (at == timed) {
            return;
        }
        timed = at;
        if (timer == null) {
            timer = new Timer();
        }
        timer.schedule(new TimerTask() {
            public void run() {
                changed();
            }
        }, SENT_SHOWN + 100);
    }

    private synchronized String uploadToken() {
        return account != null && entropy.isReady() ? account.token : null;
    }

    private void sendQueued() {
        if (outbox.count(Item.QUEUED) > 0) {
            uploader.kick();
        }
    }

    /* Random, to be stored with a block and found again. */
    private String newMark() {
        byte[] bytes = new byte[12];
        entropy.nextBytes(bytes, 0, bytes.length);
        StringBuffer mark = new StringBuffer();
        for (int i = 0; i < bytes.length; i++) {
            mark.append(HEX.charAt((bytes[i] >> 4) & 15)).append(HEX.charAt(bytes[i] & 15));
        }
        return mark.toString();
    }

    private void saveSeed() {
        try {
            SeedStore.save(entropy);
        } catch (Exception e) {
            report("Could not save the random seed");
        }
    }

    private synchronized void saveCertificates() {
        if (certificates.isChanged()) {
            try {
                Records.write(CERTIFICATE_STORE, certificates.save());
            } catch (Exception ignored) {
                // Only costs time on a later connection.
            }
        }
    }

    private void save(Account a) throws Exception {
        byte[] salt = new byte[32];
        entropy.nextBytes(salt, 0, salt.length);
        Records.write(ACCOUNT_STORE, a.encode(salt, deviceKey));
    }

    private void report(String message) {
        synchronized (this) {
            problem = message;
        }
        changed();
    }

    private void changed() {
        Runnable r = listener;
        if (r != null) {
            r.run();
        }
    }

    private static String age(long milliseconds) {
        long minutes = milliseconds / 60000;
        if (minutes < 0) {
            return "date unknown";
        }
        if (minutes < 1) {
            return "just now";
        }
        if (minutes < 60) {
            return minutes + " min ago";
        }
        if (minutes < 48 * 60) {
            return minutes / 60 + " h ago";
        }
        return minutes / (24 * 60) + " days ago";
    }

    private static String describe(Throwable e) {
        if (e instanceof ServerCheckException) {
            return e.getMessage();
        }
        if (e instanceof HttpStatusException) {
            HttpStatusException status = (HttpStatusException) e;
            if (status.status == 401) {
                return "Token not accepted. Import a new one.";
            }
            if (status.status == 429) {
                return status.retryAfter > 0
                        ? "Too many requests. Wait " + status.retryAfter + " s."
                        : "Too many requests. Try later.";
            }
            return "Are.na replied with error " + status.status;
        }
        if (e instanceof IOException) {
            return "Network: " + (e.getMessage() == null ? e.toString() : e.getMessage());
        }
        if (e instanceof SecurityException) {
            return "Network access was not allowed";
        }
        if (e instanceof OutOfMemoryError) {
            return "Not enough memory";
        }
        return "Error: " + e;
    }

    /*
     * One fetch of the channel list. Once it is no longer the current one, after
     * stopRefresh(), nothing it finds is used: a stuck socket may keep its
     * thread alive for a while.
     */
    private final class Refresh implements Runnable, ChannelSync.Progress {
        final HttpClient http = new HttpClient(ArenaApi.HOST, dialer, RETRY_DELAY);
        private final Account owner;
        String progress = "Connecting...";

        Refresh(Account owner) {
            this.owner = owner;
        }

        public void run() {
            String failure = null;
            try {
                ArenaApi api = new ArenaApi(http, owner.token);
                long userId = owner.userId;
                if (userId == 0) {
                    User user = api.me();
                    userId = user.id;
                    keep(new Account(owner.token, user.id, user.name));
                }
                keep(ChannelSync.fetch(api, userId, this));
            } catch (Throwable e) {
                failure = describe(e);
            } finally {
                http.close();
                finish(failure);
            }
        }

        public void fetched(int count, int total) {
            synchronized (App.this) {
                progress = "Fetched " + count + " of " + total + "...";
            }
            changed();
        }

        private void keep(Account found) throws Exception {
            synchronized (App.this) {
                if (refresh != this) {
                    return;
                }
                account = found;
                save(found);
                progress = "Fetching channels...";
            }
            changed();
        }

        private void keep(ChannelList list) throws Exception {
            synchronized (App.this) {
                if (refresh != this) {
                    return;
                }
                channels = list;
                Records.write(CHANNEL_STORE, list.encode());
            }
        }

        private void finish(String failure) {
            synchronized (App.this) {
                if (refresh == this) {
                    refresh = null;
                    problem = failure;
                }
            }
            saveCertificates();
            changed();
            if (failure == null) {
                // The network works, so this is a good time.
                sendQueued();
            }
        }
    }
}
