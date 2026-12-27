#include "link.h"
#include "finder.h"

#include <ws2tcpip.h>

#include <algorithm>
#include <chrono>
#include <cstdio>
#include <cstring>

namespace {

constexpr uint64_t PendingUs = 5ull * 1000000;
constexpr char RemoteJar[] = "/data/local/tmp/parda.jar";

void setOptions(SOCKET s, DWORD timeoutMs) {
    BOOL noDelay = TRUE;
    setsockopt(s, SOL_SOCKET, SO_RCVTIMEO, reinterpret_cast<char*>(&timeoutMs), sizeof(timeoutMs));
    setsockopt(s, SOL_SOCKET, SO_SNDTIMEO, reinterpret_cast<char*>(&timeoutMs), sizeof(timeoutMs));
    setsockopt(s, IPPROTO_TCP, TCP_NODELAY, reinterpret_cast<char*>(&noDelay), sizeof(noDelay));
}

SOCKET connectTv(const std::string& host, int port) {
    addrinfo hints = {};
    hints.ai_family = AF_INET;
    hints.ai_socktype = SOCK_STREAM;
    addrinfo* found = nullptr;
    if (getaddrinfo(host.c_str(), std::to_string(port).c_str(), &hints, &found) != 0) return INVALID_SOCKET;
    SOCKET s = socket(found->ai_family, found->ai_socktype, found->ai_protocol);
    setOptions(s, 8000);
    if (connect(s, found->ai_addr, static_cast<int>(found->ai_addrlen)) != 0) {
        closesocket(s);
        s = INVALID_SOCKET;
    }
    freeaddrinfo(found);
    return s;
}

// Runs adb without a console window. No handles are inherited, so the adb server it may
// start does not keep anything of ours open.
bool runHidden(const std::wstring& commandLine, DWORD timeoutMs) {
    std::wstring mutableLine = commandLine;
    STARTUPINFOW startup = {sizeof(startup)};
    PROCESS_INFORMATION process = {};
    if (!CreateProcessW(nullptr, &mutableLine[0], nullptr, nullptr, FALSE, CREATE_NO_WINDOW,
                        nullptr, nullptr, &startup, &process)) {
        return false;
    }
    DWORD code = 1;
    if (WaitForSingleObject(process.hProcess, timeoutMs) == WAIT_OBJECT_0) {
        GetExitCodeProcess(process.hProcess, &code);
    } else {
        TerminateProcess(process.hProcess, 1);
    }
    CloseHandle(process.hThread);
    CloseHandle(process.hProcess);
    return code == 0;
}

bool sendAll(SOCKET socket, const void* data, size_t size) {
    const char* bytes = static_cast<const char*>(data);
    while (size > 0) {
        int sent = send(socket, bytes, static_cast<int>(size), 0);
        if (sent <= 0) return false;
        bytes += sent;
        size -= sent;
    }
    return true;
}

bool receiveAll(SOCKET socket, void* data, size_t size) {
    char* bytes = static_cast<char*>(data);
    while (size > 0) {
        int got = recv(socket, bytes, static_cast<int>(size), 0);
        if (got <= 0) return false;
        bytes += got;
        size -= got;
    }
    return true;
}

SOCKET connectAdbServer() {
    SOCKET s = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP);
    sockaddr_in server = {};
    server.sin_family = AF_INET;
    server.sin_port = htons(5037);
    server.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    if (connect(s, reinterpret_cast<sockaddr*>(&server), sizeof(server)) != 0) {
        closesocket(s);
        return INVALID_SOCKET;
    }
    setOptions(s, 25000);
    return s;
}

std::string readAdbString(SOCKET s) {
    char hex[5] = {};
    if (!receiveAll(s, hex, 4)) return "";
    std::string text(strtoul(hex, nullptr, 16), '\0');
    if (!text.empty() && !receiveAll(s, &text[0], text.size())) return "";
    return text;
}

bool adbRequest(SOCKET s, const std::string& request, std::string& error) {
    char length[5];
    snprintf(length, sizeof(length), "%04x", static_cast<unsigned>(request.size()));
    std::string packet = length + request;
    char status[4];
    if (!sendAll(s, packet.data(), packet.size()) || !receiveAll(s, status, 4)) {
        error = "adb server did not answer";
        return false;
    }
    if (memcmp(status, "OKAY", 4) != 0) {
        error = readAdbString(s);
        return false;
    }
    return true;
}

// What its owner called the TV, asked once when it is first added.
std::string deviceName(const std::string& address) {
    SOCKET s = connectAdbServer();
    if (s == INVALID_SOCKET) return "";
    std::string error, name;
    if (adbRequest(s, "host:transport:" + address, error) &&
        adbRequest(s, "exec:settings get global device_name", error)) {
        char chunk[128];
        int got;
        while (name.size() < 60 && (got = recv(s, chunk, sizeof(chunk), 0)) > 0) name.append(chunk, got);
    }
    closesocket(s);
    name.erase(name.find_last_not_of("\r\n ") + 1);
    return name == "null" ? "" : name;
}

std::string hostOf(const std::string& address) {
    return address.substr(0, address.find(':'));
}

int portOf(const std::string& address) {
    size_t colon = address.find(':');
    return colon == std::string::npos ? 0 : atoi(address.c_str() + colon + 1);
}

bool sendMessage(SOCKET socket, uint8_t type, const std::string& payload) {
    std::string message(5, '\0');
    message[0] = static_cast<char>(type);
    putBig(reinterpret_cast<uint8_t*>(&message[1]), payload.size(), 4);
    message += payload;
    return sendAll(socket, message.data(), message.size());
}

bool receiveMessage(SOCKET socket, uint8_t& type, std::string& payload) {
    uint8_t header[5];
    if (!receiveAll(socket, header, sizeof(header))) return false;
    type = header[0];
    size_t size = getBig(header + 1, 4);
    if (size > 4096) return false;
    payload.assign(size, '\0');
    return size == 0 || receiveAll(socket, &payload[0], size);
}

}  // namespace

Link::Link(std::wstring adbPath, std::wstring jarPath, std::string clientKey)
    : adb_(std::move(adbPath)), jar_(std::move(jarPath)), clientKey_(std::move(clientKey)) {
    thread_ = std::thread([this] { run(); });
}

Link::~Link() {
    {
        std::lock_guard<std::mutex> lock(mutex_);
        stopping_ = true;
    }
    wake_.notify_all();
    thread_.join();
}

void Link::setNotify(HWND window, UINT message) {
    std::lock_guard<std::mutex> lock(mutex_);
    window_ = window;
    message_ = message;
}

void Link::use() {
    {
        std::lock_guard<std::mutex> lock(mutex_);
        lastUse_ = nowUs();
        if (state_ != State::Connected) retryNow_ = true;
    }
    wake_.notify_all();
}

void Link::keepAlive(bool on) {
    {
        std::lock_guard<std::mutex> lock(mutex_);
        keepAlive_ = on;
        lastUse_ = nowUs();
    }
    wake_.notify_all();
}

void Link::setTv(const Tv& tv) {
    {
        std::lock_guard<std::mutex> lock(mutex_);
        tv_ = tv;
        reconnect_ = true;
        retryNow_ = true;
        lastUse_ = tv.address.empty() ? 0 : nowUs();
        apps_.clear();
        picture_.clear();
        pending_.clear();
        code_.clear();
    }
    features_ = 0;
    pictures_++;
    wake_.notify_all();
    notify();
}

Tv Link::tv() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return tv_;
}

void Link::sendCode(const std::string& code) {
    {
        std::lock_guard<std::mutex> lock(mutex_);
        code_ = code;
    }
    wake_.notify_all();
}

void Link::rest() {
    {
        std::lock_guard<std::mutex> lock(mutex_);
        lastUse_ = 0;
        reconnect_ = true;
        pending_.clear();
    }
    wake_.notify_all();
}

void Link::setIdleMinutes(int minutes) {
    std::lock_guard<std::mutex> lock(mutex_);
    idleUs_ = minutes * 60ull * 1000000;
}

std::wstring Link::iconPath(const std::string& component) {
    return exeDir() + L"cache\\" + fromUtf8(component.substr(0, component.find('/'))) + L".png";
}

void Link::requestMissingIcons(const std::vector<TvApp>& apps) {
    std::string wanted;
    for (const TvApp& app : apps) {
        if (GetFileAttributesW(iconPath(app.component).c_str()) == INVALID_FILE_ATTRIBUTES) {
            wanted += app.component + "\n";
        }
    }
    if (!wanted.empty()) send(proto::Icons, wanted.data(), wanted.size());
}

void Link::saveIcon(const uint8_t* data, size_t size) {
    if (size < 2) return;
    size_t length = getBig(data, 2);
    if (size < 2 + length) return;
    std::string component(reinterpret_cast<const char*>(data + 2), length);
    // The name becomes a file name, so only accept what a package name can hold.
    std::string package = component.substr(0, component.find('/'));
    if (package.empty() || package.find_first_not_of("abcdefghijklmnopqrstuvwxyz"
                                                     "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789._") != std::string::npos) {
        return;
    }
    CreateDirectoryW((exeDir() + L"cache").c_str(), nullptr);
    if (FILE* file = _wfopen(iconPath(component).c_str(), L"wb")) {
        fwrite(data + 2 + length, 1, size - 2 - length, file);
        fclose(file);
        notify();
    }
}

std::string Link::error() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return error_;
}

std::vector<TvApp> Link::apps() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return apps_;
}

std::vector<uint32_t> Link::takeLatencies() {
    std::lock_guard<std::mutex> lock(mutex_);
    std::vector<uint32_t> result;
    result.swap(latencies_);
    return result;
}

bool Link::send(uint8_t type, const void* data, size_t size) {
    std::lock_guard<std::mutex> lock(sendMutex_);
    if (socket_ == INVALID_SOCKET) return false;
    std::vector<uint8_t> message(5 + size);
    message[0] = type;
    putBig(&message[1], size, 4);
    if (size) memcpy(&message[5], data, size);
    if (sendAll(socket_, message.data(), message.size())) return true;
    // Wakes the reader, which tears the connection down.
    shutdown(socket_, SD_BOTH);
    return false;
}

void Link::sendOrQueue(uint8_t type, std::string payload) {
    use();
    if (state_ == State::Connected && send(type, payload.data(), payload.size())) return;
    std::lock_guard<std::mutex> lock(mutex_);
    pending_.push_back({type, std::move(payload), nowUs()});
    if (pending_.size() > 16) pending_.pop_front();
}

void Link::key(uint8_t action, uint16_t code) {
    uint8_t payload[3] = {action};
    putBig(payload + 1, code, 2);
    sendOrQueue(proto::Key, std::string(reinterpret_cast<char*>(payload), 3));
}

void Link::text(const std::string& utf8) {
    sendOrQueue(proto::Text, utf8);
}

void Link::launch(const std::string& component) {
    sendOrQueue(proto::Launch, component);
}

void Link::openAddress(const std::string& url) {
    sendOrQueue(proto::Open, url);
}

void Link::requestPicture() {
    if (state_ == State::Connected && (features_ & proto::Preview)) send(proto::Screen);
}

std::vector<uint8_t> Link::picture() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return picture_;
}

bool Link::adbCommand(const std::wstring& arguments, DWORD timeoutMs) const {
    Tv target = tv();
    if (target.app) return false;
    return runHidden(L"\"" + adb_ + L"\" -s " + fromUtf8(target.address) + L" " + arguments, timeoutMs);
}

bool Link::wanted() const {
    return keepAlive_ || nowUs() - lastUse_ < idleUs_;
}

void Link::setState(State state) {
    state_ = state;
    notify();
}

void Link::notify() {
    HWND window;
    UINT message;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        window = window_;
        message = message_;
    }
    if (window) PostMessageW(window, message, 0, 0);
}

void Link::run() {
    std::unique_lock<std::mutex> lock(mutex_);
    while (!stopping_) {
        if (!wanted() || tv_.address.empty()) {
            wake_.wait(lock);
            continue;
        }
        retryNow_ = false;
        reconnect_ = false;
        Tv tv = tv_;
        code_.clear();
        lock.unlock();

        setState(State::Connecting);
        std::string error;
        bool opened = open(tv, error);
        if (opened) session();
        close();

        lock.lock();
        if (stopping_) break;
        if (!opened) {
            logLine("connect failed: %s", error.c_str());
            error_ = error;
            pending_.clear();
            lock.unlock();
            setState(State::Failed);
            lock.lock();
        } else if (!wanted()) {
            lock.unlock();
            setState(State::Idle);
            lock.lock();
            continue;
        }
        if (!reconnect_) {
            wake_.wait_for(lock, std::chrono::seconds(3), [this] { return stopping_ || retryNow_; });
        }
    }
}

bool Link::open(const Tv& tv, std::string& error) {
    return tv.app ? openApp(tv, error) : openAdb(tv, error);
}

bool Link::readHello(SOCKET socket, std::string& error) {
    uint8_t type;
    std::string payload;
    if (!receiveMessage(socket, type, payload)) return false;
    if (type == proto::Error) error = payload;
    if (type != proto::Hello || payload.size() < 6) return false;
    const uint8_t* data = reinterpret_cast<const uint8_t*>(payload.data());
    width_ = static_cast<int>(getBig(data + 2, 2));
    height_ = static_cast<int>(getBig(data + 4, 2));
    features_ = payload.size() > 6 ? data[6] : proto::Remote | proto::AppList;
    return true;
}

void Link::publish(SOCKET socket) {
    std::lock_guard<std::mutex> lock(sendMutex_);
    socket_ = socket;
}

bool Link::openApp(const Tv& tv, std::string& error) {
    SOCKET s = connectTv(hostOf(tv.address), portOf(tv.address));
    if (s == INVALID_SOCKET) {
        // The TV may have a new address since it was saved.
        for (const Tv& found : discoverApps(1000)) {
            if (found.id != tv.id || found.address == tv.address) continue;
            s = connectTv(hostOf(found.address), portOf(found.address));
            if (s != INVALID_SOCKET) {
                std::lock_guard<std::mutex> lock(mutex_);
                if (tv_.id == tv.id) tv_.address = found.address;
            }
        }
    }
    if (s == INVALID_SOCKET) {
        error = "TV not reachable. Is Parda open on it?";
        return false;
    }

    wchar_t computer[64] = L"Laptop";
    DWORD length = 64;
    GetComputerNameW(computer, &length);
    if (!sendMessage(s, proto::Join, clientKey_ + toUtf8(computer))) {
        closesocket(s);
        return false;
    }
    codeRejected_ = false;
    bool asked = false;
    while (true) {
        uint8_t type;
        std::string payload;
        if (!receiveMessage(s, type, payload)) {
            error = "the TV closed the connection";
            break;
        }
        if (type == proto::Hello && payload.size() >= 7) {
            const uint8_t* data = reinterpret_cast<const uint8_t*>(payload.data());
            width_ = static_cast<int>(getBig(data + 2, 2));
            height_ = static_cast<int>(getBig(data + 4, 2));
            features_ = data[6];
            publish(s);
            return true;
        }
        if (type != proto::NeedCode) {
            error = type == proto::Error ? payload : "unexpected answer from the TV";
            break;
        }
        codeRejected_ = asked;
        asked = true;
        std::string code;
        {
            std::unique_lock<std::mutex> lock(mutex_);
            code_.clear();
        }
        setState(State::Pairing);
        {
            std::unique_lock<std::mutex> lock(mutex_);
            wake_.wait_for(lock, std::chrono::seconds(55),
                           [this] { return stopping_ || reconnect_ || !code_.empty(); });
            code = code_;
        }
        if (code.empty() || !sendMessage(s, proto::Code, code)) {
            // Do not keep asking: a new code would flash on the TV every few seconds.
            std::lock_guard<std::mutex> lock(mutex_);
            lastUse_ = 0;
            error = "no code was entered";
            break;
        }
    }
    closesocket(s);
    return false;
}

bool Link::openAdb(const Tv& tv, std::string& error) {
    const std::string& address = tv.address;
    std::wstring quoted = L"\"" + adb_ + L"\"";
    SOCKET s = connectAdbServer();
    if (s == INVALID_SOCKET) {
        if (!runHidden(quoted + L" start-server", 30000)) {
            error = "could not start adb";
            return false;
        }
        s = connectAdbServer();
        if (s == INVALID_SOCKET) {
            error = "adb server is not listening";
            return false;
        }
    }
    bool ok = adbRequest(s, "host:connect:" + address, error);
    std::string reply = ok ? readAdbString(s) : "";
    closesocket(s);
    if (reply.find("connected to") == std::string::npos || reply.find("failed") != std::string::npos ||
        reply.find("cannot") != std::string::npos) {
        error = "TV not reachable";
        return false;
    }

    s = connectAdbServer();
    if (s != INVALID_SOCKET) {
        std::string refusal;
        bool accepted = adbRequest(s, "host:transport:" + address, refusal);
        closesocket(s);
        if (!accepted && refusal.find("unauthorized") != std::string::npos) {
            error = "Press Allow on the TV screen";
            return false;
        }
    }

    if (tv.name.empty()) {
        std::string name = deviceName(address);
        std::lock_guard<std::mutex> lock(mutex_);
        if (tv_.address == address && !name.empty()) tv_.name = fromUtf8(name);
    }

    std::wstring push = quoted + L" -s " + fromUtf8(address) + L" push \"" + jar_ + L"\" " + fromUtf8(RemoteJar);
    if (!runHidden(push, 20000)) {
        // Usually a stale entry after the TV restarted; forget it so the next try starts clean.
        s = connectAdbServer();
        if (s != INVALID_SOCKET) {
            std::string ignored;
            adbRequest(s, "host:disconnect:" + address, ignored);
            closesocket(s);
        }
        error = "could not copy the helper to the TV";
        return false;
    }

    std::string token = randomHex(16);
    s = connectAdbServer();
    std::string exec = std::string("exec:CLASSPATH=") + RemoteJar + " app_process /system/bin tvcast.Server " +
                       token + " 2>/data/local/tmp/parda.log";
    if (token.empty() || s == INVALID_SOCKET || !adbRequest(s, "host:transport:" + address, error) ||
        !adbRequest(s, exec, error)) {
        if (s != INVALID_SOCKET) closesocket(s);
        return false;
    }

    // Skip anything app_process prints before the helper reports its port.
    const char magic[] = "TVC1";
    int matched = 0;
    for (int i = 0; i < 4096 && matched < 4; i++) {
        char c;
        if (!receiveAll(s, &c, 1)) break;
        matched = c == magic[matched] ? matched + 1 : (c == magic[0] ? 1 : 0);
    }
    uint8_t port[2];
    SOCKET helper = INVALID_SOCKET;
    if (matched == 4 && receiveAll(s, port, sizeof(port))) {
        helper = connectTv(hostOf(address), static_cast<int>(getBig(port, 2)));
    }
    if (helper == INVALID_SOCKET || !sendAll(helper, token.data(), token.size()) || !readHello(helper, error)) {
        if (helper != INVALID_SOCKET) closesocket(helper);
        closesocket(s);
        error = "TV helper did not start";
        return false;
    }
    starter_ = s;
    publish(helper);
    return true;
}

void Link::session() {
    generation_++;
    shownPts_ = 0;
    std::deque<Pending> queued;
    {
        std::lock_guard<std::mutex> lock(mutex_);
        queued.swap(pending_);
        error_.clear();
    }
    setState(State::Connected);
    logLine("connected, display %dx%d, features %d", width(), height(), features());
    if (features_ & proto::AppList) send(proto::ListApps);
    for (const Pending& item : queued) {
        if (nowUs() - item.time < PendingUs) send(item.type, item.payload.data(), item.payload.size());
    }

    std::vector<uint8_t> buffer;
    uint64_t lastPing = 0;
    uint64_t lastReceived = nowUs();
    while (true) {
        {
            std::lock_guard<std::mutex> lock(mutex_);
            if (stopping_ || reconnect_ || !wanted()) return;
        }
        uint64_t now = nowUs();
        if (now - lastPing > 1000000) {
            lastPing = now;
            uint8_t stamp[8];
            putBig(stamp, now, 8);
            if (!send(proto::Ping, stamp, sizeof(stamp))) return;
        }
        if (now - lastReceived > 8000000) return;

        fd_set readable;
        FD_ZERO(&readable);
        FD_SET(socket_, &readable);
        timeval wait = {0, 200000};
        int ready = select(0, &readable, nullptr, nullptr, &wait);
        if (ready < 0) return;
        if (ready == 0) continue;

        char chunk[16384];
        int got = recv(socket_, chunk, sizeof(chunk), 0);
        if (got <= 0) return;
        lastReceived = nowUs();
        buffer.insert(buffer.end(), chunk, chunk + got);
        size_t at = 0;
        while (buffer.size() - at >= 5) {
            size_t size = getBig(&buffer[at + 1], 4);
            if (size > 4 * 1024 * 1024) return;
            if (buffer.size() - at - 5 < size) break;
            handle(buffer[at], buffer.data() + at + 5, size);
            at += 5 + size;
        }
        buffer.erase(buffer.begin(), buffer.begin() + at);
    }
}

void Link::handle(uint8_t type, const uint8_t* data, size_t size) {
    switch (type) {
        case proto::Pong:
            if (size == 8) pingMs_ = static_cast<int>((nowUs() - getBig(data, 8)) / 1000);
            break;
        case proto::FrameDone:
            if (size == 8) {
                uint64_t pts = getBig(data, 8);
                uint64_t now = nowUs();
                shownPts_ = pts;
                std::lock_guard<std::mutex> lock(mutex_);
                if (now > pts && latencies_.size() < 4096) latencies_.push_back(static_cast<uint32_t>(now - pts));
            }
            break;
        case proto::Apps: {
            std::vector<TvApp> apps;
            std::string all(reinterpret_cast<const char*>(data), size);
            for (size_t start = 0, end; (end = all.find('\n', start)) != std::string::npos; start = end + 1) {
                std::string line = all.substr(start, end - start);
                size_t tab = line.find('\t');
                if (tab != std::string::npos) apps.push_back({line.substr(0, tab), line.substr(tab + 1)});
            }
            requestMissingIcons(apps);
            {
                std::lock_guard<std::mutex> lock(mutex_);
                apps_ = std::move(apps);
            }
            notify();
            break;
        }
        case proto::Icon:
            saveIcon(data, size);
            break;
        case proto::Picture: {
            {
                std::lock_guard<std::mutex> lock(mutex_);
                picture_.assign(data, data + size);
            }
            pictures_++;
            notify();
            break;
        }
        case proto::Error:
            logLine("TV: %.*s", static_cast<int>(size), reinterpret_cast<const char*>(data));
            tvErrors_++;
            break;
    }
}

void Link::close() {
    std::lock_guard<std::mutex> lock(sendMutex_);
    if (socket_ != INVALID_SOCKET) {
        closesocket(socket_);
        socket_ = INVALID_SOCKET;
    }
    if (starter_ != INVALID_SOCKET) {
        closesocket(starter_);
        starter_ = INVALID_SOCKET;
    }
}
