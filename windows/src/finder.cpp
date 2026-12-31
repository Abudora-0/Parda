// FD_SETSIZE has to be set before winsock is included.
#define FD_SETSIZE 256
#include "finder.h"

#include <ws2tcpip.h>

#include <iphlpapi.h>

#include <algorithm>

namespace {

constexpr uint16_t DiscoveryPort = 47800;

// This PC's private IPv4 addresses on real networks.
std::vector<uint32_t> localAddresses() {
    std::vector<uint32_t> addresses;
    ULONG size = 32 * 1024;
    std::vector<uint8_t> buffer(size);
    auto* adapters = reinterpret_cast<IP_ADAPTER_ADDRESSES*>(buffer.data());
    const ULONG flags = GAA_FLAG_SKIP_ANYCAST | GAA_FLAG_SKIP_MULTICAST | GAA_FLAG_INCLUDE_GATEWAYS;
    if (GetAdaptersAddresses(AF_INET, flags, nullptr, adapters, &size) != NO_ERROR) return addresses;
    for (auto* a = adapters; a; a = a->Next) {
        // A gateway means a real network, not a virtual machine adapter.
        if (a->OperStatus != IfOperStatusUp || !a->FirstGatewayAddress) continue;
        for (auto* u = a->FirstUnicastAddress; u; u = u->Next) {
            uint32_t address = reinterpret_cast<sockaddr_in*>(u->Address.lpSockaddr)->sin_addr.s_addr;
            const uint8_t* b = reinterpret_cast<const uint8_t*>(&address);
            bool isPrivate = b[0] == 10 || (b[0] == 192 && b[1] == 168) || (b[0] == 172 && (b[1] & 0xf0) == 16);
            if (isPrivate) addresses.push_back(address);
        }
    }
    return addresses;
}

std::string toText(uint32_t address) {
    char text[INET_ADDRSTRLEN] = {};
    inet_ntop(AF_INET, &address, text, sizeof(text));
    return text;
}

// "PARDA!", id, port, name: one per line.
bool parseReply(const std::string& reply, const std::string& host, Tv& tv) {
    std::vector<std::string> lines;
    size_t start = 0;
    while (lines.size() < 3) {
        size_t end = reply.find('\n', start);
        if (end == std::string::npos) return false;
        lines.push_back(reply.substr(start, end - start));
        start = end + 1;
    }
    int port = atoi(lines[2].c_str());
    if (lines[0] != "PARDA!" || lines[1].size() != 16 || port <= 0 || port > 65535) return false;
    std::wstring name = fromUtf8(reply.substr(start, 60));
    tv = {name, host + ":" + std::to_string(port), lines[1], true};
    return true;
}

// Devices on a /24 that accept a connection on port 5555.
std::vector<std::string> scanAdb(uint32_t own) {
    struct Probe {
        SOCKET socket;
        std::string host;
    };
    std::vector<Probe> probes;
    for (int i = 1; i < 255; i++) {
        uint32_t address = own;
        reinterpret_cast<uint8_t*>(&address)[3] = static_cast<uint8_t>(i);
        SOCKET s = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP);
        u_long nonBlocking = 1;
        ioctlsocket(s, FIONBIO, &nonBlocking);
        sockaddr_in target = {};
        target.sin_family = AF_INET;
        target.sin_port = htons(5555);
        target.sin_addr.s_addr = address;
        connect(s, reinterpret_cast<sockaddr*>(&target), sizeof(target));
        probes.push_back({s, toText(address)});
    }

    std::vector<std::string> open;
    uint64_t deadline = nowUs() + 1500000;
    while (nowUs() < deadline) {
        fd_set writable;
        FD_ZERO(&writable);
        int waiting = 0;
        for (const Probe& p : probes) {
            if (p.socket != INVALID_SOCKET) {
                FD_SET(p.socket, &writable);
                waiting++;
            }
        }
        if (!waiting) break;
        timeval wait = {0, 100000};
        if (select(0, nullptr, &writable, nullptr, &wait) <= 0) continue;
        for (Probe& p : probes) {
            if (p.socket != INVALID_SOCKET && FD_ISSET(p.socket, &writable)) {
                open.push_back(p.host + ":5555");
                closesocket(p.socket);
                p.socket = INVALID_SOCKET;
            }
        }
    }
    for (const Probe& p : probes) {
        if (p.socket != INVALID_SOCKET) closesocket(p.socket);
    }
    return open;
}

}  // namespace

std::vector<Tv> discoverApps(int waitMs) {
    std::vector<Tv> found;
    std::vector<SOCKET> sockets;
    // One socket per network, or the broadcast only leaves through the default one.
    for (uint32_t own : localAddresses()) {
        SOCKET s = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP);
        BOOL broadcast = TRUE;
        setsockopt(s, SOL_SOCKET, SO_BROADCAST, reinterpret_cast<char*>(&broadcast), sizeof(broadcast));
        sockaddr_in local = {};
        local.sin_family = AF_INET;
        local.sin_addr.s_addr = own;
        sockaddr_in everyone = {};
        everyone.sin_family = AF_INET;
        everyone.sin_port = htons(DiscoveryPort);
        everyone.sin_addr.s_addr = INADDR_BROADCAST;
        bind(s, reinterpret_cast<sockaddr*>(&local), sizeof(local));
        sendto(s, "PARDA?", 6, 0, reinterpret_cast<sockaddr*>(&everyone), sizeof(everyone));
        sockets.push_back(s);
    }

    uint64_t deadline = nowUs() + waitMs * 1000ull;
    while (!sockets.empty() && nowUs() < deadline) {
        fd_set readable;
        FD_ZERO(&readable);
        for (SOCKET s : sockets) FD_SET(s, &readable);
        timeval wait = {0, 100000};
        if (select(0, &readable, nullptr, nullptr, &wait) <= 0) continue;
        for (SOCKET s : sockets) {
            if (!FD_ISSET(s, &readable)) continue;
            char reply[512];
            sockaddr_in from = {};
            int size = sizeof(from);
            int got = recvfrom(s, reply, sizeof(reply), 0, reinterpret_cast<sockaddr*>(&from), &size);
            Tv tv;
            if (got > 0 && parseReply(std::string(reply, got), toText(from.sin_addr.s_addr), tv) &&
                std::none_of(found.begin(), found.end(), [&](const Tv& t) { return t.id == tv.id; })) {
                found.push_back(tv);
            }
        }
    }
    for (SOCKET s : sockets) closesocket(s);
    return found;
}

Finder::~Finder() {
    if (thread_.joinable()) thread_.join();
}

void Finder::start(HWND window, UINT message) {
    if (busy_) return;
    if (thread_.joinable()) thread_.join();
    busy_ = true;
    thread_ = std::thread([this, window, message] { run(window, message); });
}

std::vector<Tv> Finder::found() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return found_;
}

void Finder::run(HWND window, UINT message) {
    std::vector<Tv> apps = discoverApps(1200);
    {
        std::lock_guard<std::mutex> lock(mutex_);
        found_ = apps;
    }
    PostMessageW(window, message, 0, 0);
    for (uint32_t own : localAddresses()) {
        std::vector<std::string> open = scanAdb(own);
        std::lock_guard<std::mutex> lock(mutex_);
        for (const std::string& address : open) {
            auto same = std::find_if(found_.begin(), found_.end(),
                                     [&](const Tv& t) { return hostOf(t.address) == hostOf(address); });
            // A TV with both is listed once, by its app's name but reached through debugging.
            if (same == found_.end()) found_.push_back({L"", address, "", false});
            else if (same->app) *same = {same->name, address, "", false};
        }
    }
    busy_ = false;
    PostMessageW(window, message, 0, 0);
}
