package arena.app;

import arena.api.ArenaApi;
import arena.api.User;
import arena.net.Dialer;
import arena.net.HttpClient;
import arena.net.HttpStatusException;
import arena.store.Account;
import arena.store.ChannelList;
import arena.store.Entropy;
import arena.store.Records;
import arena.store.SeedStore;
import arena.store.TokenFile;
import arena.sync.ChannelSync;
import arena.tls.CertificateCache;
import arena.tls.ServerCheckException;
import arena.ui.Ui;
import java.io.IOException;

/**
 * The app's state and what can be done with it; the screens only show it.
 * Network work runs on its own thread, so everything here is synchronized or
 * safe to call from any thread.
 */
public final class App implements Ui.KeyListener {
    public static final String ACCOUNT_STORE = "account";
    public static final String CHANNEL_STORE = "channels";
    public static final String CERTIFICATE_STORE = "certificates";

    private static final int RETRY_DELAY = 1000;

    public final Entropy entropy;
    private final CertificateCache certificates;
    private final Dialer dialer;
    private final String deviceKey;

    private Runnable listener;
    private Account account;
    private ChannelList channels;
    private Refresh refresh;
    /* Why the last thing failed, until something succeeds. */
    private String problem;

    /**
     * @param certificates the cache the dialer's server check uses
     * @param deviceKey    something particular to this phone; may be empty
     */
    public App(Entropy entropy, CertificateCache certificates, Dialer dialer, String deviceKey) {
        this.entropy = entropy;
        this.certificates = certificates;
        this.dialer = dialer;
        this.deviceKey = deviceKey;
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
        } catch (Exception e) {
            problem = "Storage error: " + e;
        }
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
        changed();
        return file.url;
    }

    /** Removes the token and everything fetched with it. */
    public void forget() {
        stopRefresh();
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
            refreshIfStale();
        }
    }

    /** Saves what should outlive this run. */
    public void shutdown() {
        stopRefresh();
        saveSeed();
        saveCertificates();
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
        }
    }
}
