package tvcast;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.Surface;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * The TV app's side of docs/protocol.md: answers searches, lets a client in (with the code on screen
 * the first time) and plays what it sends. It only runs while the app is on screen.
 */
final class Receiver {
    interface Screen {
        void showWaiting();
        void showCode(String code);
        void showConnected(String client);
        /** Returns where to draw video, or null if the screen is not ready. */
        Surface showVideo() throws InterruptedException;
        void hideVideo();
    }

    static final int DISCOVERY_PORT = 47800;
    static final int PORT = 47801;

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final int SILENCE_MS = 10000;
    private static final int PAIRING_MS = 60000;

    private final Context context;
    private final Screen screen;
    private final SharedPreferences store;
    private final SecureRandom random = new SecureRandom();
    private final Object busy = new Object();
    private ServerSocket server;
    private DatagramSocket discovery;
    private WifiManager.MulticastLock lock;
    private volatile Socket client;

    Receiver(Context context, Screen screen) {
        this.context = context;
        this.screen = screen;
        store = context.getSharedPreferences("parda", Context.MODE_PRIVATE);
    }

    String name() {
        String name = Settings.Global.getString(context.getContentResolver(), "device_name");
        return name != null && name.length() > 0 ? name : Build.MODEL;
    }

    private String id() {
        String id = store.getString("id", null);
        if (id == null) {
            id = String.format(Locale.US, "%016x", random.nextLong());
            store.edit().putString("id", id).apply();
        }
        return id;
    }

    void start() throws IOException {
        // Some Wi-Fi drivers drop broadcasts unless an app holds this.
        WifiManager wifi = (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        lock = wifi.createMulticastLock("parda");
        lock.acquire();

        server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new InetSocketAddress(PORT));
        discovery = new DatagramSocket(null);
        discovery.setReuseAddress(true);
        discovery.bind(new InetSocketAddress(DISCOVERY_PORT));

        new Thread() {
            @Override
            public void run() {
                answerSearches();
            }
        }.start();
        new Thread() {
            @Override
            public void run() {
                accept();
            }
        }.start();
    }

    void stop() {
        close(client);
        try {
            server.close();
        } catch (Exception e) {
            e.printStackTrace();
        }
        if (discovery != null) discovery.close();
        if (lock != null && lock.isHeld()) lock.release();
    }

    private void answerSearches() {
        byte[] buffer = new byte[64];
        byte[] reply = ("PARDA!\n" + id() + "\n" + PORT + "\n" + name()).getBytes(UTF8);
        try {
            while (true) {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                discovery.receive(packet);
                if (!"PARDA?".equals(new String(buffer, 0, packet.getLength(), UTF8))) continue;
                discovery.send(new DatagramPacket(reply, reply.length, packet.getSocketAddress()));
            }
        } catch (IOException e) {
            // closed by stop()
        }
    }

    private void accept() {
        try {
            while (true) {
                final Socket socket = server.accept();
                new Thread() {
                    @Override
                    public void run() {
                        serve(socket);
                    }
                }.start();
            }
        } catch (IOException e) {
            // closed by stop()
        }
    }

    private static final class Message {
        int type;
        int length;
        byte[] data = new byte[1024];

        void read(DataInputStream in) throws IOException {
            type = in.readUnsignedByte();
            length = in.readInt();
            if (length < 0 || length > Proto.MAX_MESSAGE) throw new IOException("bad length " + length);
            if (length > data.length) data = new byte[length];
            in.readFully(data, 0, length);
        }

        String text(int from) {
            return new String(data, from, length - from, UTF8);
        }
    }

    private void serve(Socket socket) {
        try {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(SILENCE_MS);
            DataInputStream in = new DataInputStream(new BufferedInputStream(socket.getInputStream(), 64 * 1024));
            Link link = new Link(socket.getOutputStream());
            Message message = new Message();
            message.read(in);
            if (message.type != Proto.JOIN || message.length < 32) return;
            String key = new String(message.data, 0, 32, UTF8);
            String who = message.text(32);

            synchronized (busy) {
                if (client != null) {
                    link.send(Proto.ERROR, "Someone else is using this TV".getBytes(UTF8));
                    return;
                }
                client = socket;
            }
            try {
                if (!trusted(key) && !pair(socket, in, link, message, key)) return;
                socket.setSoTimeout(SILENCE_MS);
                run(in, link, message, who);
            } finally {
                synchronized (busy) {
                    client = null;
                }
                screen.showWaiting();
            }
        } catch (IOException e) {
            // the client left
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            close(socket);
        }
    }

    private boolean trusted(String key) {
        return store.getStringSet("trusted", new HashSet<String>()).contains(key);
    }

    private boolean pair(Socket socket, DataInputStream in, Link link, Message message, String key)
            throws IOException {
        String code = String.format(Locale.US, "%04d", random.nextInt(10000));
        socket.setSoTimeout(PAIRING_MS);
        screen.showCode(code);
        link.send(Proto.NEED_CODE, new byte[0]);
        int wrong = 0;
        long deadline = System.currentTimeMillis() + PAIRING_MS;
        while (wrong < 3 && System.currentTimeMillis() < deadline) {
            message.read(in);
            if (message.type != Proto.CODE) continue;
            if (code.equals(message.text(0))) {
                Set<String> keys = new HashSet<String>(store.getStringSet("trusted", new HashSet<String>()));
                keys.add(key);
                store.edit().putStringSet("trusted", keys).apply();
                return true;
            }
            wrong++;
            if (wrong < 3) link.send(Proto.NEED_CODE, new byte[0]);
        }
        return false;
    }

    private void run(DataInputStream in, Link link, Message message, String who)
            throws IOException, InterruptedException {
        AudioManager sound = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        android.util.DisplayMetrics size = context.getResources().getDisplayMetrics();
        link.send(Proto.HELLO, ByteBuffer.allocate(7)
                .putShort((short) Proto.VERSION)
                .putShort((short) size.widthPixels)
                .putShort((short) size.heightPixels)
                .put((byte) 0).array());
        screen.showConnected(who);

        Video video = new Video(link);
        Audio audio = new Audio();
        try {
            while (true) {
                message.read(in);
                ByteBuffer data = ByteBuffer.wrap(message.data, 0, message.length);
                try {
                    switch (message.type) {
                        case Proto.PING:
                            link.send(Proto.PONG, message.data, message.length);
                            break;
                        case Proto.KEY:
                            mediaKey(sound, data.get(), data.getShort());
                            break;
                        case Proto.VIDEO_START:
                            video.stop();
                            Surface surface = screen.showVideo();
                            if (surface == null) throw new IllegalStateException("the screen is not ready");
                            video.start(data.getShort(), data.getShort(), surface);
                            break;
                        case Proto.VIDEO_FRAME:
                            video.frame(message.data, 8, message.length - 8, data.getLong());
                            break;
                        case Proto.VIDEO_STOP:
                            video.stop();
                            screen.hideVideo();
                            break;
                        case Proto.AUDIO_START:
                            audio.start(data.getInt(), data.get());
                            break;
                        case Proto.AUDIO_DATA:
                            audio.data(message.data, message.length);
                            break;
                        case Proto.AUDIO_STOP:
                            audio.stop();
                            break;
                        default:
                            break;
                    }
                } catch (Exception e) {
                    e.printStackTrace();
                    link.send(Proto.ERROR, String.valueOf(e).getBytes(UTF8));
                }
            }
        } finally {
            video.stop();
            audio.stop();
            screen.hideVideo();
        }
    }

    // An app may only press media and volume keys, which is all this needs.
    private static void mediaKey(AudioManager sound, int action, int code) {
        if (action == 1) return;  // act once per press
        switch (code) {
            case KeyEvent.KEYCODE_VOLUME_UP:
                sound.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
                break;
            case KeyEvent.KEYCODE_VOLUME_DOWN:
                sound.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                break;
            case KeyEvent.KEYCODE_VOLUME_MUTE:
                sound.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE,
                        AudioManager.FLAG_SHOW_UI);
                break;
            default:
                break;
        }
    }

    private static void close(Socket socket) {
        if (socket == null) return;
        try {
            socket.close();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }
}
