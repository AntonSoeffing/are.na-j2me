package arena.desktop;

import static arena.desktop.Checks.check;
import static arena.desktop.Checks.equal;

import arena.net.PlainDialer;
import arena.net.TransportFactory;
import arena.sync.Updates;
import arena.tls.Transport;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Offline checks of the over-the-air updates: versions, the JAD, when to look and to ask. */
public final class UpdateTest {
    private static final String URL = "http://dl.example/folder/arena/Arena.jad";

    public static void main(String[] args) {
        try {
            formats();
            checks();
            asking();
            plain();
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
        System.out.println("updates: " + Checks.count + " checks passed");
        // Connection threads would linger otherwise.
        System.exit(0);
    }

    private static byte[] jad(String version, String more) throws IOException {
        return ("MIDlet-Name: Are.na\r\nMIDlet-Version: " + version
                + "\r\nMIDlet-Vendor: Arena J2ME\r\nMIDlet-Jar-Size: 400000\r\n" + more)
                .getBytes("ISO-8859-1");
    }

    private static byte[] ok(byte[] body) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.write(("HTTP/1.1 200 OK\r\nContent-Length: " + body.length + "\r\n\r\n")
                .getBytes("ISO-8859-1"));
        bytes.write(body);
        return bytes.toByteArray();
    }

    private static byte[] status(int status) {
        return ("HTTP/1.1 " + status + " No\r\nContent-Length: 0\r\n\r\n").getBytes();
    }

    private static void finish(Updates updates) throws InterruptedException {
        long end = System.currentTimeMillis() + 10000;
        while (updates.isChecking()) {
            check(System.currentTimeMillis() < end, "the check ends");
            Thread.sleep(5);
        }
    }

    private static void formats() throws IOException {
        check(Updates.newer("0.11.10", "0.11.9"), "numbers, not letters");
        check(Updates.newer("0.11.0", "0.10.9") && Updates.newer("1.0", "0.99.9"), "higher parts");
        check(!Updates.newer("0.11.0", "0.11") && !Updates.newer("0.10.0", "0.11.0"), "not newer");
        String[] bad = {null, "", "1.", ".1", "1..2", "1.2.3.4", "1.2b", "12345"};
        for (int i = 0; i < bad.length; i++) {
            check(!Updates.newer(bad[i], "0.1") && !Updates.newer("9.9", bad[i]),
                    "not a version: " + bad[i]);
        }
        Updates.Offer offer = Updates.offer(jad("0.11.1", "Arena-Note: Videos\r\n"));
        equal("0.11.1", offer.version, "version");
        equal("Videos", offer.note, "note");
        check(offer.size == 400000, "size");
        // Without carriage returns, a value broken over lines, no size, no note.
        offer = Updates.offer(("MIDlet-Name: Are.na\nMIDlet-Vendor: Arena\n  J2ME\n"
                + "MIDlet-Version: 0.11.1").getBytes("ISO-8859-1"));
        check(offer.version.equals("0.11.1") && offer.note.length() == 0 && offer.size == 0,
                "plain lines");
        check(Updates.offer("<html>Log in</html>".getBytes()) == null, "a web page");
        check(Updates.offer(("MIDlet-Name: Takt\nMIDlet-Vendor: Takt J2ME\n"
                + "MIDlet-Version: 9.0\n").getBytes()) == null, "another app");
        check(Updates.offer(jad("0.11.1", "X: " + new String(new char[9000]))) == null,
                "too long to be ours");
    }

    private static void checks() throws Exception {
        long now = 1796727600000L;
        MemoryStore store = new MemoryStore();
        ScriptedServer server = new ScriptedServer()
                .connection(ok(jad("0.11.0", "")))
                .connection(ok(jad("0.11.1", "Arena-Note: New\r\n")))
                .connection(ok(jad("0.11.1", "")))
                .connection(status(404))
                .connection(ok("<html>".getBytes()));
        final int[] told = new int[1];
        Updates updates = new Updates(store);
        updates.setListener(new Runnable() {
            public void run() {
                told[0]++;
            }
        });

        // A build without an address, or with one it cannot use, has no updater.
        updates.configure(null, "0.11.0", server);
        updates.checkIfDue(now);
        updates.check(now);
        updates.configure("https://dl.example/Arena.jad", "0.11.0", server);
        updates.check(now);
        check(!updates.isOn() && !updates.isChecking() && server.dials == 0, "off");
        equal("0.11.0", updates.installed(), "the version is known all the same");
        check(store.entries.isEmpty(), "and nothing is stored");

        updates.configure(URL, "0.11.0", server);
        check(updates.isOn() && updates.ready() == null, "on, nothing known");
        equal("dl.example", updates.host(), "host");
        updates.checkIfDue(now);
        finish(updates);
        equal("ok", updates.status(), "checked");
        check(updates.ready() == null, "the same version is no update");
        equal("dl.example", server.hosts.get(0), "host asked");
        check(server.requests.get(0).startsWith("GET /folder/arena/Arena.jad HTTP/1.1\r\n"
                + "Host: dl.example\r\n"), "request: " + server.requests.get(0));
        check(server.requests.get(0).indexOf("Authorization") < 0, "no token goes there");

        updates.checkIfDue(now + Updates.EVERY - 1);
        check(!updates.isChecking() && server.requests.size() == 1, "once a day");
        updates.checkIfDue(now + Updates.EVERY);
        finish(updates);
        equal("0.11.1", updates.ready(), "newer version");
        equal("New", updates.note(), "with its note");
        updates.checkIfDue(now);
        finish(updates);
        check(server.requests.size() == 3, "a clock put back checks again");

        long at = updates.checkedAt();
        updates.check(now + 5000);
        finish(updates);
        check(updates.status().indexOf("404") >= 0, "failure: " + updates.status());
        check(updates.checkedAt() == at, "a failure is not a check");
        equal("0.11.1", updates.ready(), "what was known stays");
        updates.check(now + 6000);
        finish(updates);
        equal("Not the app's descriptor", updates.status(), "some other page");
        Thread.sleep(50);
        check(told[0] == 5, "told of every check: " + told[0]);

        Updates again = new Updates(store);
        again.configure(URL, "0.11.0", new ScriptedServer());
        check("0.11.1".equals(again.ready()) && again.checkedAt() == at, "kept over a restart");
        Updates installed = new Updates(store);
        installed.configure(URL, "0.11.1", new ScriptedServer());
        check(installed.ready() == null, "up to date after installing");
    }

    private static void asking() throws Exception {
        long now = 1796727600000L;
        long hour = 60 * 60000L;
        MemoryStore store = new MemoryStore();
        // A check that fails is tried again after an hour, not at once.
        ScriptedServer server = new ScriptedServer().connection(status(404))
                .connection(ok(jad("0.11.1", "")));
        Updates updates = new Updates(store);
        updates.configure(URL, "0.11.0", server);
        updates.checkIfDue(now);
        finish(updates);
        updates.checkIfDue(now + hour - 1);
        check(!updates.isChecking() && server.requests.size() == 1, "not at once again");
        check(!updates.takeQuestion(now), "nothing newer, no question");
        updates.checkIfDue(now + hour);
        finish(updates);
        check(server.requests.size() == 2, "but in an hour");

        check(updates.takeQuestion(now), "a newer one is asked about");
        check(!updates.takeQuestion(now) && !updates.takeQuestion(now + Updates.SILENCE - 1),
                "once, then silence");
        equal("0.11.1", updates.ready(), "the hint stays meanwhile");
        Updates again = new Updates(store);
        again.configure(URL, "0.11.0", new ScriptedServer());
        check(!again.takeQuestion(now + 1000), "silence kept over a restart");
        check(again.takeQuestion(now + Updates.SILENCE), "for three days");
        check(again.takeQuestion(now - 1000), "a clock put back asks");
    }

    private static void plain() throws Exception {
        final StringBuilder opened = new StringBuilder();
        final ByteArrayOutputStream sent = new ByteArrayOutputStream();
        final byte[] reply = ok(jad("0.11.9", ""));
        PlainDialer dialer = new PlainDialer(new TransportFactory() {
            public Transport newTransport() {
                return new Transport() {
                    private final InputStream in = new ByteArrayInputStream(reply);

                    public void open(String host, int port) {
                        opened.append(host).append(':').append(port);
                    }

                    public InputStream openInputStream() {
                        return in;
                    }

                    public OutputStream openOutputStream() {
                        return sent;
                    }

                    public void close() {
                        opened.append(" closed");
                    }
                };
            }
        }, 5000);
        Updates updates = new Updates(new MemoryStore());
        updates.configure(URL, "0.11.0", dialer);
        updates.check(1000);
        finish(updates);
        equal("0.11.9", updates.ready(), "over the plain connection");
        check(opened.toString().startsWith("dl.example:80"), "port 80: " + opened);
        check(sent.toString("ISO-8859-1").startsWith("GET /folder/arena/Arena.jad "), "as is");
    }
}
