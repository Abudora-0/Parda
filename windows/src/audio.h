#pragma once

#include "link.h"

#include <atomic>
#include <thread>

// Sends whatever the laptop is playing (WASAPI loopback) as 48 kHz stereo PCM.
class Audio {
public:
    explicit Audio(Link& link) : link_(link) {}
    ~Audio() { stop(); }

    void start();
    void stop();

private:
    void run();

    Link& link_;
    std::thread thread_;
    std::atomic<bool> running_{false};
};
