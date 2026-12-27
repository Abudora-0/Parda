#pragma once

#include "common.h"

#include <atomic>
#include <condition_variable>
#include <deque>
#include <mutex>
#include <thread>
#include <vector>

struct TvApp {
    std::string component;
    std::string label;
};

// Owns the connection to the TV, keeps it alive and reconnects. For an ADB TV it starts the helper
// first. Drops the connection after a few idle minutes so nothing stays in the TV's RAM.
class Link {
public:
    enum class State { Idle, Connecting, Pairing, Connected, Failed };

    Link(std::wstring adbPath, std::wstring jarPath, std::string clientKey);
    ~Link();

    void setNotify(HWND window, UINT message);
    void setTv(const Tv& tv);
    Tv tv() const;
    void setIdleMinutes(int minutes);
    void use();
    void keepAlive(bool on);
    void sendCode(const std::string& code);  // answers the Parda app's pairing request
    bool codeRejected() const { return codeRejected_; }
    void rest();  // drops the connection or the attempt, until the next use

    bool send(uint8_t type, const void* data = nullptr, size_t size = 0);
    void key(uint8_t action, uint16_t code);
    void text(const std::string& utf8);
    void launch(const std::string& component);
    void openAddress(const std::string& url);
    void requestPicture();  // does not count as use
    std::vector<uint8_t> picture() const;

    // Runs "adb -s <tv> <arguments>" and waits for it. ADB TVs only.
    bool adbCommand(const std::wstring& arguments, DWORD timeoutMs) const;

    State state() const { return state_; }
    int features() const { return features_; }
    std::string error() const;
    std::vector<TvApp> apps() const;
    // Where the TV's icon for an app is cached once it has arrived.
    static std::wstring iconPath(const std::string& component);
    int width() const { return width_; }
    int height() const { return height_; }
    int pingMs() const { return pingMs_; }
    unsigned generation() const { return generation_; }
    unsigned tvErrors() const { return tvErrors_; }
    unsigned pictures() const { return pictures_; }
    uint64_t shownPts() const { return shownPts_; }
    std::vector<uint32_t> takeLatencies();

private:
    void run();
    bool wanted() const;
    bool open(const Tv& tv, std::string& error);
    bool openApp(const Tv& tv, std::string& error);
    bool openAdb(const Tv& tv, std::string& error);
    bool readHello(SOCKET socket, std::string& error);
    void publish(SOCKET socket);
    void requestMissingIcons(const std::vector<TvApp>& apps);
    void saveIcon(const uint8_t* data, size_t size);
    void session();
    void handle(uint8_t type, const uint8_t* data, size_t size);
    void sendOrQueue(uint8_t type, std::string payload);
    void close();
    void setState(State state);
    void notify();

    const std::wstring adb_, jar_;
    const std::string clientKey_;

    std::thread thread_;
    mutable std::mutex mutex_;
    std::mutex sendMutex_;
    std::condition_variable wake_;
    Tv tv_;
    SOCKET socket_ = INVALID_SOCKET;
    SOCKET starter_ = INVALID_SOCKET;  // the ADB stream that runs the helper
    bool stopping_ = false;
    bool keepAlive_ = false;
    bool retryNow_ = false;
    bool reconnect_ = false;
    uint64_t idleUs_ = 5ull * 60 * 1000000;
    uint64_t lastUse_ = 0;
    std::string error_, code_;
    std::vector<TvApp> apps_;
    std::vector<uint8_t> picture_;
    std::vector<uint32_t> latencies_;
    struct Pending {
        uint8_t type;
        std::string payload;
        uint64_t time;
    };
    std::deque<Pending> pending_;

    std::atomic<State> state_{State::Idle};
    std::atomic<bool> codeRejected_{false};
    std::atomic<int> width_{1280}, height_{720}, pingMs_{0}, features_{0};
    std::atomic<unsigned> generation_{0}, tvErrors_{0}, pictures_{0};
    std::atomic<uint64_t> shownPts_{0};
    HWND window_ = nullptr;
    UINT message_ = 0;
};
