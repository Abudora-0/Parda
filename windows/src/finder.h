#pragma once

#include "common.h"

#include <atomic>
#include <mutex>
#include <thread>
#include <vector>

// Asks the local networks for TVs running the Parda app. Waits up to waitMs for answers.
std::vector<Tv> discoverApps(int waitMs);

// Looks for TVs in the background: Parda apps first, then devices with ADB open on port 5555.
class Finder {
public:
    ~Finder();

    void start(HWND window, UINT message);
    bool busy() const { return busy_; }
    std::vector<Tv> found() const;

private:
    void run(HWND window, UINT message);

    std::thread thread_;
    std::atomic<bool> busy_{false};
    mutable std::mutex mutex_;
    std::vector<Tv> found_;
};
