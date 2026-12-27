package app.parda.phone;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

/**
 * Runs the network code on a PC, without a phone. See android\README.md.
 *
 *   PcTest app                   join a pretend Parda TV app, on this machine only
 *   PcTest serve PORT BITS FILE  be that pretend TV for a phone, saving the video it casts to FILE;
 *                                BITS is the features byte, the code is 4271
 *   PcTest key DIR               write a key, its public half and a signature, to check with adb and openssl
 *   PcTest find                  search the local network
 *   PcTest tv HOST JAR KEYFILE   drive a real TV over ADB (asks "Allow debugging" the first time)
 */
public final class PcTest {
    private static final String CLIENT_ID = "00112233445566778899aabbccddeeff";

    public static void main(String[] args) throws Exception {
        if (args[0].equals("app")) joinPretendTv();
        else if (args[0].equals("key")) writeKey(new File(args[1]));
        else if (args[0].equals("find")) find();
        else if (args[0].equals("serve")) serve(Integer.parseInt(args[1]), Integer.parseInt(args[2]), args[3]);
        else if (args[0].equals("tv")) drive(args[1], new File(args[2]), new File(args[3]));
        System.exit(0);  // the link's threads would keep it running
    }

    private static void writeKey(File dir) throws Exception {
        File der = new File(dir, "key.der");
        AdbKey key = AdbKey.load(der);
        String pem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(Files.readAllBytes(der.toPath()))
                + "\n-----END PRIVATE KEY-----\n";
        Files.write(new File(dir, "key.pem").toPath(), pem.getBytes(Protocol.UTF8));
        // adbd checks a signature with the token taken as a SHA-1 digest; openssl can do the same.
        byte[] token = new byte[20];
        new SecureRandom().nextBytes(token);
        Files.write(new File(dir, "token").toPath(), token);
        Files.write(new File(dir, "signature").toPath(), key.sign(token));
        byte[] pub = key.publicKey("x");
        System.out.println(new String(pub, 0, pub.length - 1, Protocol.UTF8).split(" ")[0]);
    }

    private static void find() throws IOException {
        long start = Link.now();
        Discovery.Found print = new Discovery.Found() {
            @Override
            public void found(Tv tv) {
                System.out.println(tv.kindLabel() + ": " + tv.name + " at " + tv.address() + " " + tv.id);
            }
        };
        Discovery.findApps(print);
        Discovery.findAdb(print);
        System.out.println("searched in " + (Link.now() - start) + " ms");
    }

    private static Link link(byte[] helper, File keyFile) {
        final Link[] holder = new Link[1];
        final String[] last = {""};
        holder[0] = new Link(helper, keyFile, new File(keyFile.getParentFile(), "icons"), CLIENT_ID, "PC test",
                new Link.Listener() {
                    @Override
                    public synchronized void linkChanged() {
                        Link link = holder[0];
                        if (link == null) return;
                        String now = link.state() + " features=" + link.features() + " apps=" + link.apps().size()
                                + (link.state() == Link.State.FAILED ? " " + link.error() : "");
                        if (!now.equals(last[0])) System.out.println(now);
                        last[0] = now;
                    }
                });
        holder[0].setForeground(true);
        return holder[0];
    }

    private static void waitFor(Link link, Link.State state, int seconds) throws Exception {
        long deadline = Link.now() + seconds * 1000;
        while (link.state() != state) {
            if (Link.now() > deadline) throw new AssertionError("no " + state + ", still " + link.state());
            Thread.sleep(20);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        System.out.println("ok: " + what);
    }

    /** Plays the TV app's side of docs/protocol.md and records what arrives. */
    private static final class PretendTv extends Thread {
        final ServerSocket server;
        int features;
        OutputStream video;
        private int frames;
        private long bytes;
        private long since = Link.now();
        final List<String> seen = new ArrayList<String>();
        boolean trusted;

        PretendTv(int port) throws IOException {
            server = new ServerSocket(port, 4, InetAddress.getByName("127.0.0.1"));
            setDaemon(true);
        }

        @Override
        public void run() {
            while (true) {
                try (Socket client = server.accept()) {
                    serve(client);
                } catch (IOException e) {
                    // the client left
                }
            }
        }

        private void serve(Socket client) throws IOException {
            DataInputStream in = new DataInputStream(client.getInputStream());
            int wrong = 0;
            while (true) {
                Protocol.Message message = Protocol.read(in);
                if (message.type == Protocol.PING) {
                    reply(client, Protocol.PONG, message.payload);
                    continue;
                }
                if (video != null) {
                    if (message.type == Protocol.VIDEO_FRAME) {
                        frame(client, message.payload);
                        continue;
                    }
                    if (message.type == Protocol.AUDIO_DATA) continue;
                    System.out.println("got " + message.type + " "
                            + (message.type == Protocol.KEY ? Arrays.toString(message.payload)
                            : new String(message.payload, Protocol.UTF8)));
                }
                synchronized (seen) {
                    seen.add(message.type + ":" + new String(message.payload, Protocol.UTF8));
                }
                boolean right = message.type == Protocol.CODE
                        && Arrays.equals(message.payload, "4271".getBytes(Protocol.UTF8));
                if (right) trusted = true;
                if (message.type == Protocol.CODE && !right && ++wrong == 3) return;
                if (message.type == Protocol.JOIN || message.type == Protocol.CODE) {
                    if (trusted) {
                        reply(client, Protocol.HELLO, ByteBuffer.allocate(7)
                                .putShort((short) 1).putShort((short) 1920).putShort((short) 1080)
                                .put((byte) features)
                                .array());
                    } else {
                        reply(client, Protocol.NEED_CODE, new byte[0]);
                    }
                }
            }
        }

        private void frame(Socket client, byte[] payload) throws IOException {
            reply(client, Protocol.FRAME_DONE, Arrays.copyOf(payload, 8));
            video.write(payload, 8, payload.length - 8);
            frames++;
            bytes += payload.length - 8;
            long ms = Link.now() - since;
            if (ms >= 2000) {
                System.out.println("video: " + frames * 1000 / ms + " fps, " + bytes * 8 / ms + " kbps");
                frames = 0;
                bytes = 0;
                since = Link.now();
            }
        }

        private void reply(Socket client, int type, byte[] payload) throws IOException {
            client.getOutputStream().write(Protocol.frame(type, payload, 0, payload.length));
        }

        String next(int index) throws InterruptedException {
            for (int i = 0; i < 200; i++) {
                synchronized (seen) {
                    if (seen.size() > index) return seen.get(index);
                }
                Thread.sleep(10);
            }
            return "";
        }
    }

    private static void joinPretendTv() throws Exception {
        check(Discovery.parse("PARDA!\n0123456789abcdef\n47801\nBedroom", "10.0.0.5").address()
                .equals("10.0.0.5:47801"), "discovery reply is read");
        check(Discovery.parse("PARDA!\nnot-an-id\n47801\nx", "10.0.0.5") == null, "bad reply is ignored");

        PretendTv tv = new PretendTv(0);
        tv.start();
        File dir = Files.createTempDirectory("parda").toFile();
        Link link = link(new byte[0], new File(dir, "key"));
        link.select(new Tv(Tv.APP, "0123456789abcdef", "Pretend", "127.0.0.1", tv.server.getLocalPort()));

        waitFor(link, Link.State.CODE, 5);
        check(tv.next(0).equals(Protocol.JOIN + ":" + CLIENT_ID + "PC test"), "join comes first");
        Thread.sleep(9000);
        check(link.state() == Link.State.CODE, "waits for the code longer than the silence limit");
        link.submitCode("0000");
        Thread.sleep(300);
        check(link.codeRequests() == 2 && link.state() == Link.State.CODE, "wrong code is asked again");
        link.submitCode("4271");
        waitFor(link, Link.State.CONNECTED, 5);
        check(link.features() == 0, "TV app has no remote features");

        link.press(24);
        String key = tv.next(3);
        check(key.startsWith(Protocol.KEY + ":") && key.charAt(key.length() - 1) == 24, "key arrives");

        Thread.sleep(2500);
        check(link.state() == Link.State.CONNECTED, "stays connected with pings");

        link.setForeground(false);
        waitFor(link, Link.State.IDLE, 15);
        check(true, "lets the TV go in the background");
        link.setForeground(true);
        waitFor(link, Link.State.CONNECTED, 5);
        check(true, "comes back without a code");

        tv.trusted = false;
        link.select(link.tv());
        waitFor(link, Link.State.CODE, 5);
        link.cancel();
        Thread.sleep(4000);
        check(link.state() != Link.State.CODE && link.state() != Link.State.CONNECTED,
                "cancelled code does not come back by itself");
    }

    private static void serve(int port, int features, String file) throws Exception {
        PretendTv tv = new PretendTv(port);
        tv.features = features;
        try (OutputStream video = new FileOutputStream(file)) {
            tv.video = video;
            tv.start();
            tv.join();
        }
    }

    private static void drive(String host, File jar, File keyFile) throws Exception {
        Link link = link(Files.readAllBytes(jar.toPath()), keyFile);
        link.select(new Tv(Tv.ADB, "", host, host, Tv.ADB_PORT));
        waitFor(link, Link.State.CONNECTED, 90);
        System.out.println("name: " + link.tv().name);
        for (int i = 0; i < 50 && link.apps().isEmpty(); i++) Thread.sleep(100);
        Thread.sleep(3000);
        System.out.println("ping " + link.pingMs() + " ms");
        int icons = 0;
        for (Link.App app : link.apps()) {
            if (link.icon(app.component).exists()) icons++;
            System.out.println("  " + app.label);
        }
        System.out.println(icons + " of " + link.apps().size() + " app pictures");
    }

    private PcTest() {
    }
}
