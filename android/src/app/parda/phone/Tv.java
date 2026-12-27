package app.parda.phone;

/** A TV this phone knows, reached through its Parda app or through ADB. */
final class Tv {
    static final int APP = 0;
    static final int ADB = 1;
    static final int ADB_PORT = 5555;

    final int kind;
    /** Stable id from the Parda app; empty for ADB TVs, which are known by address. */
    final String id;
    String name;
    String host;
    int port;

    Tv(int kind, String id, String name, String host, int port) {
        this.kind = kind;
        this.id = id;
        this.name = name;
        this.host = host;
        this.port = port;
    }

    String address() {
        return host + ":" + port;
    }

    String kindLabel() {
        return kind == APP ? "Parda app" : "ADB debugging";
    }

    boolean same(Tv other) {
        if (kind != other.kind) return false;
        return kind == APP ? id.equals(other.id) : host.equals(other.host) && port == other.port;
    }
}
