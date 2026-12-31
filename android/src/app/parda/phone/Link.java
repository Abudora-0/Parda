package app.parda.phone;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * Owns the connection to the selected TV: connects, keeps it alive and reconnects. Drops it when
 * nobody is using it, so nothing stays in the TV's memory and other devices can have the TV.
 */
final class Link {
    enum State {
        IDLE, CONNECTING,
        /** Waiting for the TV's viewer to allow ADB debugging from this phone. */
        ALLOW,
        /** Waiting for the code the TV app is showing. */
        CODE,
        CONNECTED, FAILED
    }

    /** Called from background threads whenever something worth showing changes. */
    interface Listener {
        void linkChanged();
    }

    static final class App {
        final String component;
        final String label;

        App(String component, String label) {
            this.component = component;
            this.label = label;
        }
    }

    private static final class Pending {
        final int type;
        final byte[] payload;
        final long time = now();

        Pending(int type, byte[] payload) {
            this.type = type;
            this.payload = payload;
        }
    }

    private static final String REMOTE_JAR = "/data/local/tmp/parda.jar";
    private static final String REMOTE_APK = "/data/local/tmp/parda-tv.apk";
    private static final int INSTALL_TIMEOUT_MS = 120000;
    private static final int CONNECT_TIMEOUT_MS = 3000;
    private static final int SILENCE_TIMEOUT_MS = 8000;
    private static final int CODE_TIMEOUT_MS = 120000;
    private static final long PENDING_MS = 5000;
    private static final long RETRY_MS = 3000;
    private static final long BACKGROUND_GRACE_MS = 10000;
    private static final Logger LOG = Logger.getLogger("parda");

    private final byte[] helper;
    private final File keyFile;
    private final File iconDir;
    private final String clientId;
    private final String clientName;
    private final Listener listener;
    private final ScheduledExecutorService sender = Executors.newSingleThreadScheduledExecutor();
    private final Object writeLock = new Object();

    // guarded by this
    private Tv tv;
    private boolean foreground;
    private boolean keepAlive;
    private boolean paused;
    private boolean retryNow;
    private boolean switched;
    private long lastUse;
    private long idleMs = 5 * 60000;
    private final List<Pending> pending = new ArrayList<Pending>();
    private final List<Integer> latencies = new ArrayList<Integer>();

    private volatile Socket socket;
    private volatile Socket adbSocket;  // holds the ADB stream that runs the helper
    private volatile OutputStream out;  // set once the TV is ready for messages
    private volatile State state = State.IDLE;
    private volatile String error = "";
    private volatile List<App> apps = Collections.emptyList();
    private volatile int features;
    private volatile int codeRequests;
    private volatile int generation;
    private volatile int tvErrors;
    private volatile int pingMs;
    private volatile long shownPts;

    Link(byte[] helper, File keyFile, File iconDir, String clientId, String clientName, Listener listener) {
        this.helper = helper;
        this.keyFile = keyFile;
        this.iconDir = iconDir;
        this.clientId = clientId;
        this.clientName = clientName;
        this.listener = listener;
        Thread thread = new Thread("link") {
            @Override
            public void run() {
                Link.this.run();
            }
        };
        thread.setDaemon(true);
        thread.start();
        sender.scheduleWithFixedDelay(new Runnable() {
            @Override
            public void run() {
                tick();
            }
        }, 1, 1, TimeUnit.SECONDS);
    }

    static long now() {
        return System.nanoTime() / 1000000;
    }

    Tv tv() {
        synchronized (this) {
            return tv;
        }
    }

    State state() {
        return state;
    }

    /** Why the last connection failed, when there is something to say beyond "not reachable". */
    String error() {
        return error;
    }

    List<App> apps() {
        return apps;
    }

    int features() {
        return features;
    }

    /** How many times the TV app has asked for a code on this connection. */
    int codeRequests() {
        return codeRequests;
    }

    /** Changes with every new connection. */
    int generation() {
        return generation;
    }

    int tvErrors() {
        return tvErrors;
    }

    int pingMs() {
        return pingMs;
    }

    long shownPts() {
        return shownPts;
    }

    /** Milliseconds from capture to shown, for the frames acknowledged since the last call. */
    synchronized List<Integer> takeLatencies() {
        List<Integer> result = new ArrayList<Integer>(latencies);
        latencies.clear();
        return result;
    }

    File icon(String component) {
        return new File(iconDir, component.split("/")[0] + ".png");
    }

    void select(Tv target) {
        synchronized (this) {
            tv = target;
            switched = true;
            paused = false;
            lastUse = now();
            pending.clear();
            apps = Collections.emptyList();
            // What it can do until it says so itself.
            features = target != null && target.kind == Tv.ADB
                    ? Protocol.FEATURE_REMOTE | Protocol.FEATURE_APPS : 0;
            error = "";
            state = State.IDLE;
            // Inside the lock, so it can only close the old connection.
            abort();
            notifyAll();
        }
        listener.linkChanged();
    }

    /** Somebody pressed something: stay connected, or connect again. */
    synchronized void use() {
        lastUse = now();
        paused = false;
        if (state != State.CONNECTED) retryNow = true;
        notifyAll();
    }

    synchronized void setForeground(boolean on) {
        foreground = on;
        lastUse = now();
        if (on && state != State.CONNECTED) retryNow = true;
        notifyAll();
    }

    /** Casting holds the connection open however long nobody touches the phone. */
    synchronized void keepAlive(boolean on) {
        keepAlive = on;
        lastUse = now();
        notifyAll();
    }

    synchronized void setIdleMinutes(int minutes) {
        idleMs = minutes * 60000L;
    }

    void key(int action, int code) {
        post(Protocol.KEY, ByteBuffer.allocate(3).put((byte) action).putShort((short) code).array());
    }

    void press(int code) {
        key(Protocol.KEY_PRESS, code);
    }

    void text(String text) {
        post(Protocol.TEXT, text.getBytes(Protocol.UTF8));
    }

    void launch(String component) {
        post(Protocol.LAUNCH, component.getBytes(Protocol.UTF8));
    }

    void submitCode(String code) {
        final byte[] payload = code.getBytes(Protocol.UTF8);
        sender.execute(new Runnable() {
            @Override
            public void run() {
                send(Protocol.CODE, payload);
            }
        });
    }

    /** Gives up until the user asks again, so the TV does not keep showing codes. */
    void cancel() {
        synchronized (this) {
            paused = true;
            notifyAll();
        }
        abort();
    }

    private void post(int type, byte[] payload) {
        use();
        queue(type, payload);
    }

    // Sends from the sender thread, keeping the message briefly while there is no connection.
    private void queue(final int type, final byte[] payload) {
        synchronized (this) {
            if (state != State.CONNECTED) {
                pending.add(new Pending(type, payload));
                if (pending.size() > 16) pending.remove(0);
                return;
            }
            sender.execute(new Runnable() {
                @Override
                public void run() {
                    send(type, payload);
                }
            });
        }
    }

    boolean send(int type, byte[] payload) {
        return send(type, payload, payload.length);
    }

    /** Writes on the calling thread, so it must not be the main one. */
    boolean send(int type, byte[] payload, int length) {
        OutputStream target = out;
        if (target == null) return false;
        try {
            byte[] message = Protocol.frame(type, payload, 0, length);
            synchronized (writeLock) {
                target.write(message);
            }
            return true;
        } catch (IOException e) {
            // Wakes the reader, which tears the connection down.
            abort();
            return false;
        }
    }

    private void tick() {
        if (out == null) return;
        boolean wanted;
        synchronized (this) {
            wanted = wanted();
        }
        if (!wanted) {
            abort();
            return;
        }
        send(Protocol.PING, ByteBuffer.allocate(8).putLong(now()).array());
    }

    private boolean wanted() {
        if (tv == null || paused) return false;
        return keepAlive || now() - lastUse < (foreground ? idleMs : BACKGROUND_GRACE_MS);
    }

    private void setState(State next) {
        state = next;
        listener.linkChanged();
    }

    private void run() {
        try {
            while (true) {
                Tv target;
                synchronized (this) {
                    while (!wanted()) wait();
                    target = tv;
                    switched = false;
                    retryNow = false;
                }
                codeRequests = 0;
                setState(State.CONNECTING);
                Exception failure = null;
                try {
                    if (target.kind == Tv.APP) openApp(target);
                    else openAdb(target);
                    session(target);
                } catch (IOException e) {
                    failure = e;
                } catch (GeneralSecurityException e) {
                    failure = e;
                } catch (RuntimeException e) {
                    failure = e;
                } finally {
                    close();
                }
                synchronized (this) {
                    if (switched) continue;
                }
                // An unanswered question on the TV must not come up again by itself.
                if (state == State.CODE || state == State.ALLOW) {
                    error = state == State.CODE ? "Not joined: the TV's code was not entered"
                            : "Not joined: allow this phone on the TV";
                    synchronized (this) {
                        paused = true;
                        pending.clear();
                    }
                    setState(State.FAILED);
                    continue;
                }
                if (!stillWanted()) {
                    setState(State.IDLE);
                    continue;
                }
                LOG.warning("connection to " + target.address() + " failed: " + failure);
                error = failure instanceof Protocol.Refused ? failure.getMessage() : "";
                synchronized (this) {
                    pending.clear();
                }
                setState(State.FAILED);
                synchronized (this) {
                    if (!retryNow && !switched) wait(RETRY_MS);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private synchronized boolean stillWanted() {
        return wanted();
    }

    private void openApp(Tv target) throws IOException {
        try {
            socket = connect(target.host, target.port);
        } catch (IOException e) {
            relocate(target);
            socket = connect(target.host, target.port);
        }
        // Written before anything else can use the connection: it has to come first.
        byte[] join = (clientId + clientName).getBytes(Protocol.UTF8);
        OutputStream stream = socket.getOutputStream();
        stream.write(Protocol.frame(Protocol.JOIN, join, 0, join.length));
        out = stream;
    }

    // The TV's address can change; its id does not.
    private void relocate(final Tv target) throws IOException {
        final boolean[] found = {false};
        Discovery.findApps(new Discovery.Found() {
            @Override
            public void found(Tv other) {
                if (!other.same(target)) return;
                target.host = other.host;
                target.port = other.port;
                target.name = other.name;
                found[0] = true;
            }
        });
        if (!found[0]) throw new IOException("TV not found");
    }

    private void openAdb(Tv target) throws IOException, GeneralSecurityException {
        AdbKey key = AdbKey.load(keyFile);
        Socket control = new Socket();
        adbSocket = control;
        Adb adb = Adb.connect(control, target.host, target.port, key, new Runnable() {
            @Override
            public void run() {
                setState(State.ALLOW);
            }
        });
        if (state == State.ALLOW) setState(State.CONNECTING);
        if (target.name.equals(target.host) && !adb.model().isEmpty()) target.name = adb.model();
        adb.push(helper, REMOTE_JAR);

        byte[] secret = new byte[16];
        new SecureRandom().nextBytes(secret);
        StringBuilder token = new StringBuilder();
        for (byte b : secret) token.append(String.format("%02x", b));
        Adb.Stream starter = adb.open("exec:CLASSPATH=" + REMOTE_JAR + " app_process /system/bin tvcast.Server "
                + token + " 2>/data/local/tmp/parda.log");
        int port = readPort(starter);

        socket = connect(target.host, port);
        OutputStream stream = socket.getOutputStream();
        stream.write(token.toString().getBytes(Protocol.UTF8));
        out = stream;
    }

    /**
     * Installs an app over a connection of its own, so the remote keeps working meanwhile.
     * Blocks, and expects a TV that has already allowed this phone.
     */
    boolean install(Tv target, byte[] apk) throws IOException, GeneralSecurityException {
        try (Socket control = new Socket()) {
            Adb adb = Adb.connect(control, target.host, target.port, AdbKey.load(keyFile), new Runnable() {
                @Override
                public void run() {
                }
            });
            // Old TVs take a while to install anything.
            control.setSoTimeout(INSTALL_TIMEOUT_MS);
            adb.push(apk, REMOTE_APK);
            return adb.open("exec:pm install -r " + REMOTE_APK + "; rm " + REMOTE_APK).readAll().contains("Success");
        }
    }

    // Skips anything app_process prints before the helper reports "TVC1" and its port.
    private static int readPort(Adb.Stream starter) throws IOException {
        byte[] magic = {'T', 'V', 'C', '1'};
        byte[] next = new byte[1];
        int matched = 0;
        for (int i = 0; i < 4096 && matched < magic.length; i++) {
            starter.readFully(next);
            matched = next[0] == magic[matched] ? matched + 1 : next[0] == magic[0] ? 1 : 0;
        }
        if (matched < magic.length) throw new IOException("TV helper did not start");
        byte[] port = new byte[2];
        starter.readFully(port);
        return (port[0] & 0xff) << 8 | (port[1] & 0xff);
    }

    private static Socket connect(String host, int port) throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(SILENCE_TIMEOUT_MS);
            return socket;
        } catch (IOException e) {
            socket.close();
            throw e;
        }
    }

    // Reads until the connection ends, which always shows as an exception.
    private void session(Tv target) throws IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream(), 16 * 1024));
        while (true) {
            Protocol.Message message = Protocol.read(in);
            handle(target, message.type, message.payload);
        }
    }

    private void handle(Tv target, int type, byte[] payload) throws IOException {
        ByteBuffer data = ByteBuffer.wrap(payload);
        switch (type) {
            case Protocol.HELLO:
                data.position(6);
                features = data.hasRemaining() ? data.get()
                        : target.kind == Tv.ADB ? Protocol.FEATURE_REMOTE | Protocol.FEATURE_APPS : 0;
                socket.setSoTimeout(SILENCE_TIMEOUT_MS);
                connected();
                break;
            case Protocol.NEED_CODE:
                socket.setSoTimeout(CODE_TIMEOUT_MS);
                codeRequests++;
                setState(State.CODE);
                break;
            case Protocol.PONG:
                if (payload.length == 8) pingMs = (int) (now() - data.getLong());
                break;
            case Protocol.APPS:
                readApps(new String(payload, Protocol.UTF8));
                break;
            case Protocol.ICON:
                saveIcon(data);
                break;
            case Protocol.FRAME_DONE:
                if (payload.length == 8) frameDone(data.getLong());
                break;
            case Protocol.ERROR:
                String text = new String(payload, Protocol.UTF8);
                // Before Hello an error is the reason the TV is about to hang up.
                if (state != State.CONNECTED) throw new Protocol.Refused(text);
                LOG.warning("TV: " + text);
                tvErrors++;
                break;
            default:
                break;
        }
    }

    private void connected() {
        generation++;
        shownPts = 0;
        error = "";
        synchronized (this) {
            state = State.CONNECTED;
            if ((features & Protocol.FEATURE_APPS) != 0) queue(Protocol.LIST_APPS, new byte[0]);
            for (Pending item : pending) {
                if (now() - item.time < PENDING_MS) queue(item.type, item.payload);
            }
            pending.clear();
        }
        listener.linkChanged();
    }

    private synchronized void frameDone(long pts) {
        shownPts = pts;
        long latency = System.nanoTime() / 1000 - pts;
        if (latency >= 0 && latency < 10000000 && latencies.size() < 4096) latencies.add((int) (latency / 1000));
    }

    private void readApps(String all) {
        List<App> list = new ArrayList<App>();
        StringBuilder missing = new StringBuilder();
        for (String line : all.split("\n")) {
            int tab = line.indexOf('\t');
            if (tab < 0) continue;
            App app = new App(line.substring(0, tab), line.substring(tab + 1));
            list.add(app);
            if (!icon(app.component).exists()) missing.append(app.component).append('\n');
        }
        apps = list;
        if (missing.length() > 0) queue(Protocol.ICONS, missing.toString().getBytes(Protocol.UTF8));
        listener.linkChanged();
    }

    private void saveIcon(ByteBuffer data) throws IOException {
        if (data.remaining() < 2) return;
        int length = data.getShort() & 0xffff;
        if (data.remaining() < length) return;
        String component = new String(data.array(), 2, length, Protocol.UTF8);
        // The name becomes a file name, so only accept what a package name can hold.
        if (!component.split("/")[0].matches("[A-Za-z0-9_][A-Za-z0-9._]*")) return;
        iconDir.mkdirs();
        try (OutputStream file = new FileOutputStream(icon(component))) {
            file.write(data.array(), 2 + length, data.limit() - 2 - length);
        }
        listener.linkChanged();
    }

    private void abort() {
        closeQuietly(socket);
        closeQuietly(adbSocket);
    }

    private void close() {
        out = null;
        abort();
        socket = null;
        adbSocket = null;
    }

    private static void closeQuietly(Socket socket) {
        if (socket == null) return;
        try {
            socket.close();
        } catch (IOException e) {
            LOG.fine(e.toString());
        }
    }
}
