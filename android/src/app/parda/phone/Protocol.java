package app.parda.phone;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;

/** The messages of docs/protocol.md: u8 type, u32 length, payload, all big-endian. */
final class Protocol {
    static final int KEY = 0x01;
    static final int TEXT = 0x02;
    static final int LAUNCH = 0x03;
    static final int LIST_APPS = 0x04;
    static final int PING = 0x05;
    static final int ICONS = 0x06;
    static final int JOIN = 0x07;
    static final int CODE = 0x08;
    static final int VIDEO_START = 0x10;
    static final int VIDEO_FRAME = 0x11;
    static final int VIDEO_STOP = 0x12;
    static final int AUDIO_START = 0x20;
    static final int AUDIO_DATA = 0x21;
    static final int AUDIO_STOP = 0x22;

    static final int HELLO = 0x81;
    static final int PONG = 0x82;
    static final int APPS = 0x83;
    static final int FRAME_DONE = 0x84;
    static final int ERROR = 0x85;
    static final int ICON = 0x86;
    static final int NEED_CODE = 0x87;

    static final int FEATURE_REMOTE = 1;
    static final int FEATURE_APPS = 2;

    static final int KEY_DOWN = 0;
    static final int KEY_UP = 1;
    static final int KEY_PRESS = 2;

    static final Charset UTF8 = Charset.forName("UTF-8");
    private static final int MAX_MESSAGE = 4 * 1024 * 1024;

    /** The TV said no, in words worth showing. */
    static final class Refused extends IOException {
        Refused(String reason) {
            super(reason);
        }
    }

    static final class Message {
        final int type;
        final byte[] payload;

        Message(int type, byte[] payload) {
            this.type = type;
            this.payload = payload;
        }
    }

    static byte[] frame(int type, byte[] payload, int offset, int length) {
        return ByteBuffer.allocate(5 + length).put((byte) type).putInt(length).put(payload, offset, length).array();
    }

    static Message read(DataInputStream in) throws IOException {
        int type = in.readUnsignedByte();
        int length = in.readInt();
        if (length < 0 || length > MAX_MESSAGE) throw new IOException("bad message length " + length);
        byte[] payload = new byte[length];
        in.readFully(payload);
        return new Message(type, payload);
    }

    private Protocol() {
    }
}
