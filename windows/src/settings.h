#pragma once

#include "common.h"

#include <vector>

// Saved next to the program in parda.ini.
struct Settings {
    std::vector<Tv> tvs;
    int current = 0;
    std::string clientKey;  // how a Parda TV app recognises this laptop
    std::wstring adb;       // empty: the bundled one
    int fps = 60;
    int monitor = 0;
    bool sound = true;
    bool closeToTray = true;
    bool hotkey = true;
    bool preview = true;
    bool checkUpdates = true;
    bool trayHintShown = false;
    int idleMinutes = 5;
    int lastUpdateCheck = 0;  // days since 1601

    Tv tv() const { return tvs.empty() ? Tv{} : tvs[current]; }
    // Adds the TV, or updates the saved one with the same id or host, and selects it.
    void choose(const Tv& tv);
    void forget(int index);
    void load();
    void mergeSameTv();
    void save() const;
};
