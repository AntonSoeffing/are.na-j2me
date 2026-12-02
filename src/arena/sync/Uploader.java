package arena.sync;

import arena.api.ArenaApi;
import arena.api.Upload;
import arena.media.FileNames;
import arena.media.JpegTurn;
import arena.net.ByteBody;
import arena.net.Dialer;
import arena.net.HttpClient;
import arena.net.HttpResponse;
import arena.net.HttpStatusException;
import arena.net.RequestBody;
import arena.net.ResponseHandler;
import arena.net.SendProgress;
import arena.net.UnconfirmedException;
import arena.store.Item;
import arena.store.Outbox;
import arena.tls.ServerCheckException;
import java.io.IOException;
import java.util.Calendar;
import java.util.Date;

/**
 * Sends the queued items of the outbox, one at a time, on a thread of its own.
 * A photo, recording or file is uploaded first: ask for an address, PUT the
 * bytes there, then create the block. Each step is stored, so an interrupted
 * item carries on where it was. A block is never asked for twice without first
 * looking whether it is already there. Connecting an existing block needs no
 * such care: Are.na refuses to connect it to a channel twice.
 *
 * Network trouble is waited out with growing pauses, which end early if a
 * server is heard from. A reply that refuses one item marks it as failed; a
 * refused token stops everything until kick().
 */
public final class Uploader {
    /** An upload address is not reused after this; it expires after an hour. */
    static final long ADDRESS_LIFE = 55 * 60 * 1000;

    private static final int[] DELAYS = {10, 30, 60, 120, 300, 600};
    /* The connection is checked before a request that must not be repeated. */
    private static final long CHECK_AFTER = 15000;
    /* Open connections are closed once unused for this long. */
    private static final long LINGER = 60000;
    /* A thread that has shown no sign of life for this long is given up on. */
    private static final long STUCK = 5 * 60 * 1000;
    private static final int UPLOAD_TRIES = 3;
    /* A pause for network trouble is not cut short sooner than this. */
    private static final long SETTLE = 5000;
    /* An item is given up on after running out of memory this often. */
    private static final int MEMORY_TRIES = 3;
    private static final ResponseHandler IGNORE = new ResponseHandler() {
        public void handle(HttpResponse response) {
        }
    };

    /** What the uploader needs to know from the app. */
    public interface Source {
        /** The access token, or null if nothing can be sent at present. */
        String token();
    }

    private final Outbox outbox;
    private final Dialer dialer;
    private final Source source;
    private final int retryDelay;

    /** Told which channels have just changed on Are.na. */
    public interface Delivered {
        void changed(long[] channels);
    }

    private Runnable listener;
    private Delivered delivered;
    private Runnable idleWork;
    private Runnable lowMemory;
    private Files files;

    private Worker worker;
    /* Counts calls that give the thread reason to look again. */
    private int signals;
    private boolean warm;
    /* Why nothing is sent until kick(), or null. */
    private String blocked;
    private long retryAt;
    private int failures;
    /* When the network last failed, if the pause is for that; else 0. */
    private long lostAt;
    /* How often in a row there was not enough memory. */
    private int shortages;

    private volatile Item sending;
    private volatile int percent;
    private volatile String message;
    private volatile int sent;
    private volatile long sentAt;

    /** @param retryDelay milliseconds HttpClient waits before its second try */
    public Uploader(Outbox outbox, Dialer dialer, Source source, int retryDelay) {
        this.outbox = outbox;
        this.dialer = dialer;
        this.source = source;
        this.retryDelay = retryDelay;
    }

    /** Whom to tell when something to show has changed. */
    public void setListener(Runnable listener) {
        this.listener = listener;
    }

    public void setDelivered(Delivered delivered) {
        this.delivered = delivered;
    }

    /** Work done on the thread when it has nothing else to do and may use the network. */
    public void setIdleWork(Runnable idleWork) {
        this.idleWork = idleWork;
    }

    /** What frees memory, for another try at an item that ran out of it. */
    public void setLowMemory(Runnable lowMemory) {
        this.lowMemory = lowMemory;
    }

    /**
     * A server has just answered, so a pause made because the network failed
     * need not be sat out.
     *
     * @param now the time, in System.currentTimeMillis() time
     */
    public synchronized void networkWorks(long now) {
        if (lostAt != 0 && blocked == null && retryAt > now && now - lostAt >= SETTLE) {
            lostAt = 0;
            retryAt = 0;
            wake();
        }
    }

    /** Where file items are read from. */
    public void setFiles(Files files) {
        this.files = files;
    }

    /** Sends what is queued now, without waiting any longer. */
    public void kick() {
        Worker stuck = null;
        synchronized (this) {
            blocked = null;
            retryAt = 0;
            failures = 0;
            lostAt = 0;
            shortages = 0;
            if (worker != null && sending != null
                    && System.currentTimeMillis() - worker.alive > STUCK) {
                stuck = worker;
                worker = null;
                sending = null;
            }
            wake();
        }
        if (stuck != null) {
            stuck.stop();
        }
    }

    /** Connects in advance, because something is about to be sent. */
    public synchronized void warm() {
        warm = true;
        wake();
    }

    /** Stops sending. The items stay queued; kick() starts again. */
    public void stop() {
        Worker old;
        synchronized (this) {
            old = worker;
            worker = null;
            sending = null;
            warm = false;
            // A late reply must not start it again.
            lostAt = 0;
            signals++;
            notifyAll();
        }
        if (old != null) {
            old.stop();
        }
    }

    /** The item being sent, or null. */
    public Item sending() {
        return sending;
    }

    /** How much of the upload being made has gone, or -1 outside an upload. */
    public int percent() {
        return percent;
    }

    /** Why sending is held up, or null if it is not. */
    public String problem() {
        return message;
    }

    /** Blocks created since the app started. */
    public int sentCount() {
        return sent;
    }

    /** When the last block was created, in System.currentTimeMillis() time. */
    public long sentAt() {
        return sentAt;
    }

    /**
     * Sends the next queued item on the calling thread, without any pause. For
     * tests; the app calls kick().
     *
     * @return false if there was nothing to send
     */
    public boolean sendNext() {
        String token = source.token();
        Worker current;
        synchronized (this) {
            if (worker == null) {
                worker = new Worker();
            }
            current = worker;
        }
        Item item = outbox.next();
        if (token == null || item == null) {
            return false;
        }
        current.send(item, token);
        return true;
    }

    /** Whether the last try left the sender waiting for kick(). */
    public synchronized boolean isBlocked() {
        return blocked != null;
    }

    /** Seconds until the next try after a failure, or 0. */
    public synchronized int retryIn() {
        long left = retryAt - System.currentTimeMillis();
        return left > 0 ? (int) ((left + 999) / 1000) : 0;
    }

    /* Call while synchronized. */
    private void wake() {
        signals++;
        if (worker == null) {
            worker = new Worker();
        }
        if (!worker.started) {
            worker.started = true;
            new Thread(worker).start();
        }
        notifyAll();
    }

    private void changed() {
        Runnable r = listener;
        if (r != null) {
            r.run();
        }
    }

    /*
     * One thread and its connections. Once it is no longer the uploader's
     * worker it changes nothing: a stuck socket may keep it alive for a while.
     */
    private final class Worker implements Runnable, SendProgress {
        boolean started;
        /* When this thread last got somewhere. */
        volatile long alive = System.currentTimeMillis();
        private HttpClient api;
        private HttpClient storage;
        private boolean stopped;

        public void run() {
            try {
                serve();
            } finally {
                // Also after something unforeseen: the next call starts afresh.
                synchronized (Uploader.this) {
                    if (worker == this) {
                        worker = null;
                        sending = null;
                        percent = -1;
                    }
                }
                closeConnections();
            }
        }

        private void serve() {
            while (true) {
                int seen;
                synchronized (Uploader.this) {
                    if (worker != this) {
                        break;
                    }
                    seen = signals;
                }
                // Asked without holding our lock, as the app has one of its own.
                String token = source.token();
                Item item = null;
                boolean connect = false;
                synchronized (Uploader.this) {
                    if (worker != this) {
                        break;
                    }
                    if (token != null && blocked == null
                            && System.currentTimeMillis() >= retryAt) {
                        item = outbox.next();
                    }
                    if (item == null && warm) {
                        connect = token != null;
                        warm = false;
                    }
                }
                if (item != null) {
                    send(item, token);
                } else if (connect) {
                    connect();
                } else {
                    if (token != null && idleWork != null) {
                        prepare();
                    }
                    rest(seen);
                }
            }
        }

        private void prepare() {
            try {
                idleWork.run();
            } catch (Throwable ignored) {
                // Only saves time later.
            }
        }

        /* Waits for the next try, a signal, or the time to hang up. */
        private void rest(int seen) {
            boolean hangUp = false;
            synchronized (Uploader.this) {
                if (worker != this || signals != seen) {
                    return;
                }
                long now = System.currentTimeMillis();
                long wait = 0;
                if (retryAt > now && blocked == null) {
                    wait = retryAt - now;
                }
                boolean open = (api != null && api.isOpen())
                        || (storage != null && storage.isOpen());
                if (open && (wait == 0 || wait > LINGER)) {
                    wait = LINGER;
                }
                try {
                    Uploader.this.wait(wait);
                } catch (InterruptedException ignored) {
                }
                hangUp = open && signals == seen
                        && System.currentTimeMillis() - now >= LINGER;
            }
            if (hangUp) {
                closeConnections();
            }
        }

        private void connect() {
            try {
                api().open();
            } catch (Throwable ignored) {
                // The request that follows will say what is wrong.
            }
        }

        void send(Item item, String token) {
            synchronized (Uploader.this) {
                if (worker != this) {
                    return;
                }
                sending = item;
                percent = -1;
                message = null;
            }
            alive = System.currentTimeMillis();
            changed();
            try {
                deliver(item, token);
            } catch (Refused e) {
                fail(item, e.getMessage());
            } catch (HttpStatusException e) {
                if (e.status == 401) {
                    block("Token not accepted. Import a new one.");
                } else if (e.status == 429) {
                    postpone(item, "Too many requests", e.retryAfter > 0 ? e.retryAfter : 60,
                            false);
                } else if (e.status == 408 || e.status >= 500) {
                    postpone(item, "Are.na replied with error " + e.status, 0, false);
                } else {
                    fail(item, e.status == 403 ? "Not allowed in one of these channels"
                            : e.status == 404 ? "A channel no longer exists"
                            : "Are.na refused it (error " + e.status + ")");
                }
            } catch (ServerCheckException e) {
                postpone(item, e.getMessage(), 0, false);
            } catch (IOException e) {
                postpone(item, e.getMessage() == null ? e.toString() : e.getMessage(), 0, true);
            } catch (SecurityException e) {
                block("Network access was not allowed");
            } catch (OutOfMemoryError e) {
                shortOfMemory(item);
            } catch (Throwable e) {
                fail(item, "Error: " + e);
            } finally {
                synchronized (Uploader.this) {
                    if (worker == this) {
                        sending = null;
                        percent = -1;
                    }
                }
                changed();
            }
        }

        private void deliver(Item item, String token) throws IOException {
            if (item.channels.length == 0 && item.removals.length == 0) {
                throw new Refused("No channel chosen");
            }
            ArenaApi arena = new ArenaApi(api(), token);
            if (item.kind == Item.CONNECT) {
                connect(arena, item);
                return;
            }
            if (item.maybeSent) {
                if (arena.hasBlock(item.channels[0], item.mark)) {
                    done(item);
                    return;
                }
                setMaybeSent(item, false);
            }
            String value = item.kind == Item.NOTE ? item.text : upload(arena, item);
            HttpClient http = api();
            if (http.isOpen() && http.idleTime() > CHECK_AFTER) {
                arena.ping();
            }
            // The user may have deleted it, or taken it back, in the meantime.
            if (!wanted(item)) {
                return;
            }
            setMaybeSent(item, true);
            // Even if the reply is lost, the channels may well have changed.
            tell(item.channels);
            try {
                arena.createBlock(value, item.title, item.description, item.mark,
                        item.channels);
            } catch (UnconfirmedException e) {
                throw e;
            } catch (HttpStatusException e) {
                if (e.status < 500 && e.status != 408) {
                    setMaybeSent(item, false);
                }
                throw e;
            } catch (IOException e) {
                // Nothing of the request left the phone.
                setMaybeSent(item, false);
                throw e;
            }
            done(item);
        }

        /*
         * One channel at a time, so that what is done need not be done again:
         * first into the new channels, then out of the others, so that the block
         * is never without a channel in between.
         */
        private void connect(ArenaApi arena, Item item) throws IOException {
            while (wanted(item)) {
                if (item.channels.length > 0) {
                    long channel = item.channels[0];
                    arena.connect(item.block, channel);
                    tell(new long[] {channel});
                    synchronized (outbox) {
                        item.channels = rest(item.channels);
                        save(item);
                    }
                } else if (item.removals.length > 0) {
                    long channel = item.removals[0];
                    remove(arena, item.block, channel, item.removalIds[0]);
                    tell(new long[] {channel});
                    synchronized (outbox) {
                        item.removals = rest(item.removals);
                        item.removalIds = rest(item.removalIds);
                        save(item);
                    }
                } else {
                    done(item);
                    return;
                }
            }
        }

        /* Takes the block out of the channel, if it is still in it. */
        private void remove(ArenaApi arena, long block, long channel, long known)
                throws IOException {
            // A known id that is gone may mean the block was connected anew.
            if (known == 0 || !arena.disconnect(known)) {
                long found = arena.findConnection(channel, block);
                if (found != 0) {
                    arena.disconnect(found);
                }
            }
        }

        private long[] rest(long[] all) {
            long[] rest = new long[all.length - 1];
            System.arraycopy(all, 1, rest, 0, rest.length);
            return rest;
        }

        private void tell(long[] channels) {
            Delivered to = delivered;
            if (to != null) {
                to.changed(channels);
            }
        }

        /* Puts the bytes on the upload server and returns what names them. */
        private String upload(ArenaApi arena, Item item) throws IOException {
            String type = contentType(item);
            long age = System.currentTimeMillis() - item.presigned;
            boolean stale = item.uploadKey.length() == 0 || age < 0 || age >= ADDRESS_LIFE;
            // A file is looked for before anything is asked of the server.
            RequestBody file = item.kind == Item.FILE && (stale || !item.uploaded)
                    ? file(item, type) : null;
            if (stale) {
                Upload fresh = arena.presign(fileName(item), type);
                synchronized (outbox) {
                    item.forgetUpload();
                    item.uploadUrl = fresh.url;
                    item.uploadKey = fresh.key;
                    item.presigned = System.currentTimeMillis();
                    save(item);
                }
            }
            Upload target = new Upload(item.uploadUrl, item.uploadKey);
            if (!item.uploaded) {
                RequestBody bytes = file != null ? file : new ByteBody(outbox.media(item));
                try {
                    storage(target.host()).send("PUT", target.path(),
                            "User-Agent: " + ArenaApi.USER_AGENT + "\r\n"
                                    + "Content-Type: " + type + "\r\n",
                            bytes, true, this, IGNORE);
                } catch (HttpStatusException e) {
                    if (e.status >= 500) {
                        throw new IOException("Upload server error " + e.status);
                    }
                    // A new address may help: this one can have expired.
                    synchronized (outbox) {
                        item.forgetUpload();
                        save(item);
                    }
                    String why = "Upload refused (error " + e.status + ")";
                    if (item.attempts + 1 >= UPLOAD_TRIES) {
                        throw new Refused(why);
                    }
                    throw new IOException(why);
                }
                synchronized (outbox) {
                    item.uploaded = true;
                    save(item);
                }
                percent = -1;
                changed();
            }
            return target.blockValue();
        }

        private RequestBody file(Item item, String type) throws IOException {
            try {
                RequestBody body = files == null ? null : files.body(item.file);
                if (body == null) {
                    throw new Refused("The file is no longer on the phone");
                }
                if (item.turn != 0) {
                    body = type.equals("image/jpeg") ? JpegTurn.turned(body, item.turn) : null;
                    if (body == null) {
                        throw new Refused("This picture cannot be turned");
                    }
                }
                return body;
            } catch (SecurityException e) {
                throw new Refused("Reading the file was not allowed");
            }
        }

        public void sent(int bytes, int total) {
            alive = System.currentTimeMillis();
            int now = total > 0 ? (int) (bytes * 100L / total) : 100;
            if (worker == this && (percent < 0 || now >= percent + 5 || now < percent
                    || (now == 100 && percent != 100))) {
                percent = now;
                changed();
            }
        }

        private boolean wanted(Item item) {
            return worker == this && !item.removed && item.state == Item.QUEUED;
        }

        private void setMaybeSent(Item item, boolean value) throws IOException {
            synchronized (outbox) {
                item.maybeSent = value;
                save(item);
            }
        }

        private void save(Item item) throws IOException {
            alive = System.currentTimeMillis();
            if (worker == this) {
                outbox.save(item);
            }
        }

        private void done(Item item) throws IOException {
            synchronized (Uploader.this) {
                if (worker != this) {
                    return;
                }
                failures = 0;
                retryAt = 0;
                lostAt = 0;
                shortages = 0;
                sentAt = System.currentTimeMillis();
                sent++;
            }
            outbox.remove(item);
        }

        /* Memory may well be there a little later, once some has been freed. */
        private void shortOfMemory(Item item) {
            Runnable free = lowMemory;
            if (free != null) {
                free.run();
            }
            boolean last;
            synchronized (Uploader.this) {
                last = ++shortages >= MEMORY_TRIES;
                if (last) {
                    shortages = 0;
                }
            }
            if (last) {
                fail(item, "Not enough memory");
            } else {
                postpone(item, "Not enough memory", 0, false);
            }
        }

        /*
         * The item stays in line and everything waits a while.
         *
         * @param network whether it is the network that failed
         */
        private void postpone(Item item, String why, int seconds, boolean network) {
            synchronized (Uploader.this) {
                if (worker != this) {
                    return;
                }
                if (seconds <= 0) {
                    seconds = DELAYS[Math.min(failures, DELAYS.length - 1)];
                }
                failures++;
                long now = System.currentTimeMillis();
                retryAt = now + seconds * 1000L;
                lostAt = network ? now : 0;
                message = why;
            }
            note(item, why, Item.QUEUED);
        }

        private void fail(Item item, String why) {
            if (worker == this) {
                note(item, why, Item.FAILED);
            }
        }

        private void note(Item item, String why, int state) {
            try {
                synchronized (outbox) {
                    // The user may have changed it while it was being sent.
                    if (item.state == Item.QUEUED) {
                        item.state = state;
                        item.attempts++;
                        item.problem = why;
                        outbox.save(item);
                    }
                }
            } catch (IOException e) {
                block(e.getMessage());
            }
        }

        private void block(String why) {
            synchronized (Uploader.this) {
                if (worker == this) {
                    blocked = why;
                    message = why;
                }
            }
        }

        private HttpClient api() throws IOException {
            synchronized (this) {
                checkStopped();
                if (api == null) {
                    api = new HttpClient(ArenaApi.HOST, dialer, retryDelay);
                }
                return api;
            }
        }

        private HttpClient storage(String host) throws IOException {
            HttpClient old = null;
            HttpClient current;
            synchronized (this) {
                checkStopped();
                if (storage == null || !storage.host().equals(host)) {
                    old = storage;
                    storage = new HttpClient(host, dialer, retryDelay);
                }
                current = storage;
            }
            if (old != null) {
                old.close();
            }
            return current;
        }

        private void checkStopped() throws IOException {
            if (stopped) {
                throw new IOException("Stopped");
            }
        }

        /* Makes the thread's requests fail, now and from here on. */
        void stop() {
            HttpClient a;
            HttpClient s;
            synchronized (this) {
                stopped = true;
                a = api;
                s = storage;
            }
            if (a != null) {
                a.abort();
            }
            if (s != null) {
                s.abort();
            }
        }

        private void closeConnections() {
            if (api != null) {
                api.close();
            }
            if (storage != null) {
                storage.close();
            }
        }
    }

    private static String contentType(Item item) throws Refused {
        if (item.kind == Item.PHOTO) {
            return "image/jpeg";
        }
        if (item.kind == Item.VOICE) {
            return "audio/wav";
        }
        String type = FileNames.pictureType(item.file);
        if (type == null) {
            throw new Refused("Not a kind of file that can be sent");
        }
        return type;
    }

    /*
     * A file keeps its name. A capture is named after when it was made, as a
     * camera would: Are.na shows the name as the title of a block that has none.
     */
    static String fileName(Item item) {
        if (item.kind == Item.FILE) {
            return FileNames.last(item.file);
        }
        Calendar when = Calendar.getInstance();
        when.setTime(new Date(item.created));
        return "W910i-" + (when.get(Calendar.YEAR) * 10000
                + (when.get(Calendar.MONTH) + 1) * 100 + when.get(Calendar.DAY_OF_MONTH)) + "-"
                + String.valueOf(1000000 + when.get(Calendar.HOUR_OF_DAY) * 10000
                        + when.get(Calendar.MINUTE) * 100 + when.get(Calendar.SECOND)).substring(1)
                + (item.kind == Item.VOICE ? ".wav" : ".jpg");
    }

    /* The item can never be sent as it is. */
    private static final class Refused extends IOException {
        Refused(String why) {
            super(why);
        }
    }
}
