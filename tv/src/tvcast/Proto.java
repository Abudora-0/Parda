package tvcast;

/** Message types, described in docs/protocol.md. */
final class Proto {
    static final int VERSION = 2;

    // client to TV
    static final int KEY = 0x01;
    static final int TEXT = 0x02;
    static final int LAUNCH = 0x03;
    static final int LIST_APPS = 0x04;
    static final int PING = 0x05;
    static final int ICONS = 0x06;
    static final int JOIN = 0x07;
    static final int CODE = 0x08;
    static final int SCREEN = 0x09;
    static final int OPEN = 0x0A;
    static final int VIDEO_START = 0x10;
    static final int VIDEO_FRAME = 0x11;
    static final int VIDEO_STOP = 0x12;
    static final int AUDIO_START = 0x20;
    static final int AUDIO_DATA = 0x21;
    static final int AUDIO_STOP = 0x22;

    // TV to client
    static final int HELLO = 0x81;
    static final int PONG = 0x82;
    static final int APPS = 0x83;
    static final int FRAME_DONE = 0x84;
    static final int ERROR = 0x85;
    static final int ICON = 0x86;
    static final int NEED_CODE = 0x87;
    static final int PICTURE = 0x89;

    // Hello features
    static final int FEATURE_REMOTE = 1;
    static final int FEATURE_APPS = 2;
    static final int FEATURE_PREVIEW = 4;

    static final int MAX_MESSAGE = 4 * 1024 * 1024;
}
