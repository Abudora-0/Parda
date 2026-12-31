package tvcast;

import android.os.Looper;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.security.MessageDigest;

/**
 * TV side of tvcast. Started over ADB with app_process, so it needs no install, and it exits
 * when the client goes away.
 *
 * Start: the only argument is a random token. It prints "TVC1" and a u16 TCP port on stdout,
 * then accepts the connection that sends that token first. Everything else runs on that socket,
 * which is much faster than relaying video through adbd.
 *
 * Message: u8 type, u32 length, payload. All numbers are big-endian.
 */
public final class Server {
    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final long IDLE_LIMIT_MS = 10000;

    private static volatile long lastMessage = System.currentTimeMillis();

    public static void main(String[] args) throws Exception {
        OutputStream starter = new FileOutputStream(FileDescriptor.out);
        System.setOut(System.err);
        Socket socket = accept(args[0].getBytes(UTF8), starter);
        DataInputStream in = new DataInputStream(
                new BufferedInputStream(socket.getInputStream(), 64 * 1024));
        final Link link = new Link(socket.getOutputStream());
        Looper.prepareMainLooper();

        final Input input = new Input();
        final Video video = new Video(link);
        final Audio audio = new Audio();
        startWatchdog(input);

        int[] size = Layer.displaySize();
        link.send(Proto.HELLO, ByteBuffer.allocate(7)
                .putShort((short) Proto.VERSION)
                .putShort((short) size[0])
                .putShort((short) size[1])
                .put((byte) (Proto.FEATURE_REMOTE | Proto.FEATURE_APPS | Proto.FEATURE_PREVIEW)).array());

        byte[] buffer = new byte[256 * 1024];
        Layer layer = null;
        try {
            while (true) {
                int type = in.readUnsignedByte();
                int length = in.readInt();
                if (length < 0 || length > Proto.MAX_MESSAGE) throw new IOException("bad length " + length);
                if (length > buffer.length) buffer = new byte[length];
                in.readFully(buffer, 0, length);
                lastMessage = System.currentTimeMillis();
                ByteBuffer data = ByteBuffer.wrap(buffer, 0, length);
                try {
                    switch (type) {
                        case Proto.KEY:
                            input.remoteKey(data.get(), data.getShort());
                            break;
                        case Proto.TEXT:
                            input.text(new String(buffer, 0, length, UTF8));
                            break;
                        case Proto.LAUNCH:
                            Apps.launch(new String(buffer, 0, length, UTF8));
                            break;
                        case Proto.LIST_APPS:
                            link.send(Proto.APPS, Apps.list().getBytes(UTF8));
                            break;
                        case Proto.PING:
                            link.send(Proto.PONG, data.array(), length);
                            break;
                        case Proto.ICONS:
                            Apps.sendIcons(link, new String(buffer, 0, length, UTF8).split("\n"));
                            break;
                        case Proto.VIDEO_START:
                            video.stop();
                            release(layer);
                            int[] display = Layer.displaySize();
                            layer = new Layer(display[0], display[1]);
                            video.start(data.getShort(), data.getShort(), layer.surface);
                            break;
                        case Proto.VIDEO_FRAME:
                            video.frame(buffer, 8, length - 8, data.getLong());
                            break;
                        case Proto.VIDEO_STOP:
                            video.stop();
                            release(layer);
                            layer = null;
                            break;
                        case Proto.SCREEN:
                            Screen.send(link);
                            break;
                        case Proto.OPEN:
                            Apps.open(new String(buffer, 0, length, UTF8));
                            break;
                        case Proto.AUDIO_START:
                            audio.start(data.getInt(), data.get());
                            break;
                        case Proto.AUDIO_DATA:
                            audio.data(buffer, length);
                            break;
                        case Proto.AUDIO_STOP:
                            audio.stop();
                            break;
                        default:
                            break;
                    }
                    if (video.running()) input.keepAwake();
                } catch (Exception e) {
                    e.printStackTrace();
                    link.send(Proto.ERROR, String.valueOf(e).getBytes(UTF8));
                }
            }
        } catch (IOException e) {
            // client closed the connection
        } finally {
            input.releaseAll();
            video.stop();
            release(layer);
            audio.stop();
            System.exit(0);
        }
    }

    private static void release(Layer layer) {
        if (layer != null) layer.release();
    }

    // Gives up if the right client does not show up within the accept timeout.
    private static Socket accept(byte[] token, OutputStream starter) throws IOException {
        ServerSocket server = new ServerSocket(0);
        server.setSoTimeout((int) IDLE_LIMIT_MS);
        int port = server.getLocalPort();
        starter.write(new byte[] {'T', 'V', 'C', '1', (byte) (port >> 8), (byte) port});
        while (true) {
            Socket socket = server.accept();
            try {
                socket.setSoTimeout((int) IDLE_LIMIT_MS);
                socket.setTcpNoDelay(true);
                byte[] offered = new byte[token.length];
                new DataInputStream(socket.getInputStream()).readFully(offered);
                if (MessageDigest.isEqual(offered, token)) {
                    socket.setSoTimeout(0);
                    server.close();
                    return socket;
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
            socket.close();
        }
    }

    // A dropped Wi-Fi link can leave the socket open, so give up when the client stops talking.
    private static void startWatchdog(final Input input) {
        Thread watchdog = new Thread() {
            @Override
            public void run() {
                while (System.currentTimeMillis() - lastMessage < IDLE_LIMIT_MS) {
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                input.releaseAll();
                System.exit(0);
            }
        };
        watchdog.setDaemon(true);
        watchdog.start();
    }
}
