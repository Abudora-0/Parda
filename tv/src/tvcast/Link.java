package tvcast;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;

final class Link {
    private final OutputStream out;

    Link(OutputStream out) {
        this.out = out;
    }

    void send(int type, byte[] payload) throws IOException {
        send(type, payload, payload.length);
    }

    synchronized void send(int type, byte[] payload, int length) throws IOException {
        byte[] message = ByteBuffer.allocate(5 + length)
                .put((byte) type)
                .putInt(length)
                .put(payload, 0, length)
                .array();
        out.write(message);
    }
}
