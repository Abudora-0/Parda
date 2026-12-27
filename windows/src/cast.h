#pragma once

#include "link.h"

#include <atomic>
#include <mutex>
#include <thread>

struct CastStats {
    int fps = 0;
    int kbps = 0;
    int latencyMs = 0;  // capture on the laptop to decoded on the TV
};

// Mirrors one screen to the TV on its own thread until stopped.
class Cast {
public:
    explicit Cast(Link& link) : link_(link) {}
    ~Cast() { stop(); }

    // monitor 0 is the primary screen.
    void start(int fps, int bitrate, int monitor);
    void stop();
    bool running() const { return running_; }
    CastStats stats() const;
    void setNotify(HWND window, UINT message) {
        window_ = window;
        message_ = message;
    }

private:
    void run(int fps, int bitrate, int monitor);

    Link& link_;
    std::thread thread_;
    std::atomic<bool> running_{false};
    mutable std::mutex mutex_;
    CastStats stats_;
    HWND window_ = nullptr;
    UINT message_ = 0;
};
