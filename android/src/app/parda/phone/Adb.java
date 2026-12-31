package app.parda.phone;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.GeneralSecurityException;

/**
 * Just enough of the ADB protocol to copy a file to a TV and run it: connect, authenticate,
 * and one stream at a time.
 */
final class Adb implements Closeable {
    private static final int CNXN = 0x4e584e43;
    private static final int AUTH = 0x48545541;
    private static final int OPEN = 0x4e45504f;
    private static final int OKAY = 0x59414b4f;
    private static final int CLSE = 0x45534c43;
    private static final int WRTE = 0x45545257;
    private static final int STLS = 0x534c5453;

    private static final int AUTH_TOKEN = 1;
    private static final int AUTH_SIGNATURE = 2;
    private static final int AUTH_PUBLIC_KEY = 3;

    private static final int VERSION = 0x01000000;
    private static final int MAX_DATA = 64 * 1024;
    // Every adbd accepts this much in one message.
    private static final int CHUNK = 4096;

    private static final int CONNECT_TIMEOUT_MS = 3000;
    private static final int TIMEOUT_MS = 10000;
    private static final int ALLOW_TIMEOUT_MS = 60000;

    private final Socket socket;
    private final DataInputStream in;
    private final OutputStream out;
    private int nextId = 1;
    private String model = "";

    private static final class Packet {
        int command;
        int arg0;
        int arg1;
        byte[] data;
    }

    /** One service on the TV, for example "sync:" or "exec:...". */
    final class Stream {
        private final int local;
        private int remote;
        private boolean closed;
        private final ByteArrayOutputStream received = new ByteArrayOutputStream();
        private byte[] current = new byte[0];
        private int position;
        private boolean acknowledged;

        private Stream(int local) {
            this.local = local;
        }

        void write(byte[] data) throws IOException {
            for (int at = 0; at < data.length; at += CHUNK) {
                acknowledged = false;
                send(WRTE, local, remote, data, at, Math.min(CHUNK, data.length - at));
                while (!acknowledged) {
                    if (closed) throw new IOException("the TV closed the stream");
                    receive();
                }
            }
        }

        void readFully(byte[] target) throws IOException {
            for (int done = 0; done < target.length; ) {
                if (position == current.length) {
                    while (received.size() == 0) {
                        if (closed) throw new IOException("the TV closed the stream");
                        receive();
                    }
                    current = received.toByteArray();
                    received.reset();
                    position = 0;
                }
                int count = Math.min(target.length - done, current.length - position);
                System.arraycopy(current, position, target, done, count);
                position += count;
                done += count;
            }
        }

        /** Everything the service prints until it ends. */
        String readAll() throws IOException {
            while (!closed) receive();
            return new String(received.toByteArray(), Protocol.UTF8);
        }

        private void receive() throws IOException {
            Packet packet = readPacket();
            if (packet.arg1 != local) return;
            if (packet.command == OKAY) {
                remote = packet.arg0;
                acknowledged = true;
            } else if (packet.command == WRTE) {
                received.write(packet.data);
                send(OKAY, local, remote);
            } else if (packet.command == CLSE) {
                closed = true;
            }
        }
    }

    private Adb(Socket socket) throws IOException {
        this.socket = socket;
        in = new DataInputStream(socket.getInputStream());
        out = socket.getOutputStream();
    }

    /**
     * Connects and authenticates. The first time, the TV asks its viewer to allow this phone:
     * askingToAllow runs when that happens.
     *
     * The socket is passed in unconnected so that the caller can cancel by closing it.
     */
    static Adb connect(Socket socket, String host, int port, AdbKey key, Runnable askingToAllow)
            throws IOException, GeneralSecurityException {
        socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
        socket.setSoTimeout(TIMEOUT_MS);
        socket.setTcpNoDelay(true);
        Adb adb = new Adb(socket);
        adb.authenticate(key, askingToAllow);
        return adb;
    }

    private void authenticate(AdbKey key, Runnable askingToAllow) throws IOException, GeneralSecurityException {
        send(CNXN, VERSION, MAX_DATA, "host::\0".getBytes(Protocol.UTF8));
        boolean signed = false;
        boolean offered = false;
        while (true) {
            Packet packet = readPacket();
            if (packet.command == CNXN) {
                readModel(new String(packet.data, Protocol.UTF8));
                socket.setSoTimeout(TIMEOUT_MS);
                return;
            }
            if (packet.command == STLS) throw new Protocol.Refused("This TV wants wireless debugging pairing, which Parda does not support");
            if (packet.command != AUTH || packet.arg0 != AUTH_TOKEN) continue;
            if (!signed) {
                signed = true;
                send(AUTH, AUTH_SIGNATURE, 0, key.sign(packet.data));
            } else if (!offered) {
                offered = true;
                send(AUTH, AUTH_PUBLIC_KEY, 0, key.publicKey("parda@phone"));
                socket.setSoTimeout(ALLOW_TIMEOUT_MS);
                askingToAllow.run();
            } else {
                throw new Protocol.Refused("The TV did not allow this phone");
            }
        }
    }

    // The banner reads "device::ro.product.name=x;ro.product.model=y;...".
    private void readModel(String banner) {
        String marker = "ro.product.model=";
        int start = banner.indexOf(marker);
        if (start < 0) return;
        int end = banner.indexOf(';', start);
        model = banner.substring(start + marker.length(), end < 0 ? banner.length() : end).trim();
    }

    String model() {
        return model;
    }

    Stream open(String service) throws IOException {
        Stream stream = new Stream(nextId++);
        send(OPEN, stream.local, 0, (service + "\0").getBytes(Protocol.UTF8));
        while (!stream.acknowledged) {
            stream.receive();
            if (stream.closed) throw new IOException("the TV refused " + service);
        }
        return stream;
    }

    void push(byte[] data, String path) throws IOException {
        Stream sync = open("sync:");
        byte[] target = (path + ",33188").getBytes(Protocol.UTF8);  // regular file, 0644
        ByteBuffer request = ByteBuffer.allocate(24 + target.length + data.length + 8 * (data.length / CHUNK + 1))
                .order(ByteOrder.LITTLE_ENDIAN);
        request.put("SEND".getBytes(Protocol.UTF8)).putInt(target.length).put(target);
        for (int at = 0; at < data.length; at += CHUNK) {
            int length = Math.min(CHUNK, data.length - at);
            request.put("DATA".getBytes(Protocol.UTF8)).putInt(length).put(data, at, length);
        }
        request.put("DONE".getBytes(Protocol.UTF8)).putInt((int) (System.currentTimeMillis() / 1000));
        byte[] bytes = new byte[request.position()];
        System.arraycopy(request.array(), 0, bytes, 0, bytes.length);
        sync.write(bytes);

        byte[] status = new byte[8];
        sync.readFully(status);
        if (status[0] != 'O') throw new IOException("could not copy the file to the TV");
        sync.write(new byte[] {'Q', 'U', 'I', 'T', 0, 0, 0, 0});
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }

    private void send(int command, int arg0, int arg1) throws IOException {
        send(command, arg0, arg1, new byte[0]);
    }

    private void send(int command, int arg0, int arg1, byte[] data) throws IOException {
        send(command, arg0, arg1, data, 0, data.length);
    }

    private void send(int command, int arg0, int arg1, byte[] data, int offset, int length) throws IOException {
        int sum = 0;
        for (int i = offset; i < offset + length; i++) sum += data[i] & 0xff;
        ByteBuffer packet = ByteBuffer.allocate(24 + length).order(ByteOrder.LITTLE_ENDIAN);
        packet.putInt(command).putInt(arg0).putInt(arg1).putInt(length).putInt(sum).putInt(~command);
        packet.put(data, offset, length);
        out.write(packet.array());
    }

    private Packet readPacket() throws IOException {
        byte[] header = new byte[24];
        in.readFully(header);
        ByteBuffer fields = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        Packet packet = new Packet();
        packet.command = fields.getInt();
        packet.arg0 = fields.getInt();
        packet.arg1 = fields.getInt();
        int length = fields.getInt();
        if (length < 0 || length > 1024 * 1024) throw new IOException("bad ADB packet");
        packet.data = new byte[length];
        in.readFully(packet.data);
        return packet;
    }
}
