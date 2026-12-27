#pragma once

#include "common.h"

struct Release {
    std::wstring version;  // "1.2"
    std::wstring url;      // of PardaSetup.exe
    std::string sha256;    // as published by GitHub
};

// Asks GitHub for the newest release. False when it cannot be reached or there is none.
bool latestRelease(Release& release);
bool isNewer(const std::wstring& version, const std::wstring& than);
// Downloads the installer and checks it against the published hash. Returns its path, or empty.
std::wstring downloadRelease(const Release& release);
