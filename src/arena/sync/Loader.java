package arena.sync;

import arena.net.Dialer;
import arena.net.HttpClient;
import java.util.Enumeration;
import java.util.Hashtable;

/**
 * Fetches what the screen on display asks for, one request at a time, on a
 * thread of its own. A connection to each server is kept open between requests
 * and closed once nothing has been wanted for a while.
 */
public final class Loader {
    /** One thing to fetch. */
    public interface Task {
        /** The server it is on; may be anything if run() is going to fail. */
        String host();

        /** Fetches it, over a connection to host(), and hands it over. */
        void run(HttpClient http) throws Exception;

        /** It cannot be had. The source must not offer it again unasked. */
        void failed(Throwable why);
    }

    /** What knows what is wanted. Asked on the loader's thread. */
    public interface Source {
        /** The next thing wanted, or null. */
        Task next();
    }

    private final Dialer dialer;
    private final int retryDelay;
    private final int linger;

    private Runnable listener;
    private Runnable lowMemory;
    private Runnable reached;
    private Source source;
    private Worker worker;
    /* Counts calls that give the thread reason to look again. */
    private int signals;

    /**
     * @param retryDelay milliseconds HttpClient waits before its second try
     * @param linger     milliseconds an unused connection is kept
     */
    public Loader(Dialer dialer, int retryDelay, int linger) {
        this.dialer = dialer;
        this.retryDelay = retryDelay;
        this.linger = linger;
    }

    /** Whom to tell when a task has finished, well or not. */
    public void setListener(Runnable listener) {
        this.listener = listener;
    }

    /**
     * What frees memory. A task that runs out of it is tried once more after
     * this, so a task must be able to run twice.
     */
    public void setLowMemory(Runnable lowMemory) {
        this.lowMemory = lowMemory;
    }

    /** Whom to tell when a server has answered. */
    public void setReached(Runnable reached) {
        this.reached = reached;
    }

    /** Fetches for this source from now on, and for no other. */
    public synchronized void want(Source source) {
        this.source = source;
        wake();
    }

    /** The source, if it is the current one, may have something more. */
    public synchronized void kick(Source source) {
        if (this.source == source) {
            wake();
        }
    }

    /** Asks this source for nothing more. What is under way is finished. */
    public synchronized void release(Source source) {
        if (this.source == source) {
            this.source = null;
            signals++;
            notifyAll();
        }
    }

    /** Like release(), but a request being made for this source is broken off. */
    public void cancel(Source source) {
        Worker old = null;
        synchronized (this) {
            if (worker != null && worker.serving == source) {
                old = worker;
                worker = null;
            }
            release(source);
        }
        if (old != null) {
            old.stop();
        }
    }

    /** Breaks off everything. want() starts again. */
    public void stop() {
        Worker old;
        synchronized (this) {
            old = worker;
            worker = null;
            source = null;
            signals++;
            notifyAll();
        }
        if (old != null) {
            old.stop();
        }
    }

    /* Call while synchronized. */
    private void wake() {
        signals++;
        if (worker == null) {
            worker = new Worker();
            new Thread(worker).start();
        }
        notifyAll();
    }

    /*
     * One thread and its connections. Once it is no longer the loader's worker
     * it hands nothing over as failed and takes nothing on.
     */
    private final class Worker implements Runnable {
        /* The source of the task under way, or null. */
        Source serving;
        /* HttpClient objects by host. */
        private final Hashtable clients = new Hashtable();
        private boolean stopped;

        public void run() {
            try {
                serve();
            } finally {
                // Also after something unforeseen: the next call starts afresh.
                synchronized (Loader.this) {
                    if (worker == this) {
                        worker = null;
                    }
                }
                close();
            }
        }

        private void serve() {
            while (true) {
                int seen;
                Source from;
                synchronized (Loader.this) {
                    if (worker != this) {
                        break;
                    }
                    seen = signals;
                    from = source;
                }
                // Asked without holding our lock, as a source has its own.
                Task task = from == null ? null : from.next();
                if (task == null) {
                    if (!rest(seen)) {
                        break;
                    }
                    continue;
                }
                synchronized (Loader.this) {
                    if (worker != this) {
                        break;
                    }
                    serving = from;
                }
                perform(task);
                synchronized (Loader.this) {
                    serving = null;
                }
                Runnable r = listener;
                if (r != null) {
                    r.run();
                }
            }
        }

        private void perform(Task task) {
            try {
                try {
                    attempt(task);
                } catch (OutOfMemoryError e) {
                    Runnable free = lowMemory;
                    if (free == null) {
                        throw e;
                    }
                    free.run();
                    attempt(task);
                }
            } catch (Throwable e) {
                boolean current;
                synchronized (Loader.this) {
                    current = worker == this;
                }
                // What was broken off on purpose has not failed.
                if (current) {
                    task.failed(e);
                }
            }
        }

        private void attempt(Task task) throws Exception {
            HttpClient http = client(task.host());
            int before = http.replies();
            try {
                task.run(http);
            } finally {
                Runnable r = reached;
                if (r != null && http.replies() != before) {
                    r.run();
                }
            }
        }

        /* Waits for a signal. False once there has been none for too long. */
        private boolean rest(int seen) {
            synchronized (Loader.this) {
                long until = System.currentTimeMillis() + linger;
                while (worker == this && signals == seen) {
                    long left = until - System.currentTimeMillis();
                    if (left <= 0) {
                        worker = null;
                        return false;
                    }
                    try {
                        Loader.this.wait(left);
                    } catch (InterruptedException e) {
                        worker = null;
                        return false;
                    }
                }
                return worker == this;
            }
        }

        private synchronized HttpClient client(String host) throws Exception {
            if (stopped) {
                throw new Exception("Stopped");
            }
            HttpClient http = (HttpClient) clients.get(host);
            if (http == null) {
                http = new HttpClient(host, dialer, retryDelay);
                clients.put(host, http);
            }
            return http;
        }

        /* Makes the thread's requests fail, now and from here on. */
        synchronized void stop() {
            stopped = true;
            for (Enumeration e = clients.elements(); e.hasMoreElements();) {
                ((HttpClient) e.nextElement()).abort();
            }
        }

        private synchronized void close() {
            for (Enumeration e = clients.elements(); e.hasMoreElements();) {
                ((HttpClient) e.nextElement()).close();
            }
            clients.clear();
        }
    }
}
