"""Test client for the TV helper. Also the shortest example of the protocol.

    set PARDA_TV=<tv address>:5555 first (and ADB=<path to adb> if it is not on PATH)

    python tvclient.py info            display size, ping, app list
    python tvclient.py key 20 20 23    press Android key codes
    python tvclient.py video FILE      play a raw H.264 file and time the decoder
"""
import os
import pathlib
import secrets
import socket
import struct
import subprocess
import sys
import threading
import time

ROOT = pathlib.Path(__file__).resolve().parent.parent
ADB = os.environ.get("ADB", "adb")
TV = os.environ.get("PARDA_TV", "192.168.1.50:5555")
REMOTE_JAR = "/data/local/tmp/parda.jar"

KEY, TEXT, LAUNCH, LIST_APPS, PING = 1, 2, 3, 4, 5
VIDEO_START, VIDEO_FRAME, VIDEO_STOP = 0x10, 0x11, 0x12
HELLO, PONG, APPS, FRAME_DONE, ERROR = 0x81, 0x82, 0x83, 0x84, 0x85


def adb_request(sock, request):
    sock.sendall(b"%04x%s" % (len(request), request.encode()))
    if read_exact(sock, 4) != b"OKAY":
        size = int(read_exact(sock, 4), 16)
        raise RuntimeError(read_exact(sock, size).decode())


def read_exact(sock, size):
    data = bytearray()
    while len(data) < size:
        chunk = sock.recv(size - len(data))
        if not chunk:
            raise EOFError("TV closed the connection")
        data += chunk
    return bytes(data)


class Tv:
    def __init__(self):
        subprocess.run([ADB, "connect", TV], check=True, capture_output=True)
        subprocess.run([ADB, "-s", TV, "push", ROOT / "out" / "parda.jar", REMOTE_JAR],
                       check=True, capture_output=True)
        token = secrets.token_hex(16)
        self.starter = socket.create_connection(("127.0.0.1", 5037), timeout=20)
        adb_request(self.starter, "host:transport:" + TV)
        adb_request(self.starter, f"exec:CLASSPATH={REMOTE_JAR} app_process /system/bin "
                                  f"tvcast.Server {token} 2>/data/local/tmp/parda.log")
        seen = b""
        while not seen.endswith(b"TVC1"):
            seen += read_exact(self.starter, 1)
        port = struct.unpack(">H", read_exact(self.starter, 2))[0]
        self.sock = socket.create_connection((TV.split(":")[0], port), timeout=20)
        self.sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        self.sock.sendall(token.encode())
        _, hello = self.read()
        self.version, self.width, self.height = struct.unpack(">HHH", hello)

    def send(self, kind, payload=b""):
        self.sock.sendall(struct.pack(">BI", kind, len(payload)) + payload)

    def read(self):
        kind, size = struct.unpack(">BI", read_exact(self.sock, 5))
        return kind, read_exact(self.sock, size)

    def wait_for(self, wanted):
        while True:
            kind, payload = self.read()
            if kind == ERROR:
                print("TV error:", payload.decode())
            if kind == wanted:
                return payload

    def ping(self):
        start = time.perf_counter()
        self.send(PING, b"x" * 8)
        self.wait_for(PONG)
        return (time.perf_counter() - start) * 1000


def access_units(stream):
    """Splits Annex-B H.264 made with access unit delimiters into frames."""
    delimiter = b"\x00\x00\x00\x01\x09"
    start = stream.find(delimiter)
    while start >= 0:
        end = stream.find(delimiter, start + 5)
        yield stream[start:end if end >= 0 else len(stream)]
        start = end


def play(tv, path, fps):
    frames = list(access_units(pathlib.Path(path).read_bytes()))
    sent, latency = {}, []

    def receive():
        while len(latency) < len(frames):
            try:
                payload = tv.wait_for(FRAME_DONE)
            except (OSError, EOFError):
                return
            pts = struct.unpack(">Q", payload)[0]
            latency.append((time.perf_counter() - sent[pts]) * 1000)

    receiver = threading.Thread(target=receive, daemon=True)
    tv.send(VIDEO_START, struct.pack(">HH", 1280, 720))
    receiver.start()
    begin = time.perf_counter()
    for number, frame in enumerate(frames):
        time.sleep(max(0, begin + number / fps - time.perf_counter()))
        sent[number] = time.perf_counter()
        tv.send(VIDEO_FRAME, struct.pack(">Q", number) + frame)
    receiver.join(3)
    tv.send(VIDEO_STOP)
    elapsed = time.perf_counter() - begin
    ordered = sorted(latency)
    print(f"sent {len(frames)} frames, shown {len(latency)}, {elapsed:.1f} s")
    if ordered:
        print(f"send to decoded ms: median {ordered[len(ordered) // 2]:.0f}, "
              f"95% {ordered[int(len(ordered) * 0.95)]:.0f}, max {ordered[-1]:.0f}")


def main():
    command, args = sys.argv[1], sys.argv[2:]
    tv = Tv()
    if command == "info":
        print(f"protocol {tv.version}, display {tv.width}x{tv.height}")
        times = sorted(tv.ping() for _ in range(20))
        print(f"ping ms: median {times[10]:.1f}, max {times[-1]:.1f}")
        tv.send(LIST_APPS)
        print(tv.wait_for(APPS).decode())
    elif command == "key":
        for code in args:
            tv.send(KEY, struct.pack(">bh", 2, int(code)))
            time.sleep(0.3)
        tv.ping()
    elif command == "video":
        play(tv, args[0], int(args[1]) if len(args) > 1 else 30)
    tv.sock.close()


if __name__ == "__main__":
    main()
