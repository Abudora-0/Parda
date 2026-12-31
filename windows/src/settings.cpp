#include "settings.h"

#include <cstdio>

namespace {

constexpr int MaxTvs = 8;

std::wstring path() {
    return exeDir() + L"parda.ini";
}

std::wstring read(const std::wstring& section, const wchar_t* name, const std::wstring& fallback = L"") {
    wchar_t value[MAX_PATH];
    GetPrivateProfileStringW(section.c_str(), name, fallback.c_str(), value, MAX_PATH, path().c_str());
    return value;
}

int readNumber(const wchar_t* name, int fallback) {
    return GetPrivateProfileIntW(L"parda", name, fallback, path().c_str());
}

void write(const std::wstring& section, const wchar_t* name, const std::wstring& value) {
    WritePrivateProfileStringW(section.c_str(), name, value.c_str(), path().c_str());
}

void writeNumber(const wchar_t* name, int value) {
    write(L"parda", name, std::to_wstring(value));
}

}  // namespace

void Settings::choose(const Tv& tv) {
    for (size_t i = 0; i < tvs.size(); i++) {
        // One entry for each TV: picking its other route replaces the saved one.
        if ((!tv.id.empty() && tvs[i].id == tv.id) || hostOf(tvs[i].address) == hostOf(tv.address)) {
            std::wstring name = tv.name.empty() ? tvs[i].name : tv.name;
            tvs[i] = tv;
            tvs[i].name = name;
            current = static_cast<int>(i);
            return;
        }
    }
    if (static_cast<int>(tvs.size()) == MaxTvs) tvs.pop_back();
    tvs.push_back(tv);
    current = static_cast<int>(tvs.size()) - 1;
}

void Settings::forget(int index) {
    if (index < 0 || index >= static_cast<int>(tvs.size())) return;
    tvs.erase(tvs.begin() + index);
    if (current > index || current >= static_cast<int>(tvs.size())) current = current > 0 ? current - 1 : 0;
}

// Older versions could save one TV twice. Its debugging entry does more, so that one stays,
// under the name the Parda app gave.
void Settings::mergeSameTv() {
    std::vector<Tv> merged;
    int chosen = 0;
    for (int i = 0; i < static_cast<int>(tvs.size()); i++) {
        const Tv& tv = tvs[i];
        size_t at = 0;
        while (at < merged.size() && hostOf(merged[at].address) != hostOf(tv.address)) at++;
        if (at == merged.size()) {
            merged.push_back(tv);
        } else if (merged[at].app && !tv.app) {
            std::wstring name = merged[at].name;
            merged[at] = tv;
            if (!name.empty()) merged[at].name = name;
        } else if (tv.app && !tv.name.empty()) {
            merged[at].name = tv.name;
        }
        if (i == current) chosen = static_cast<int>(at);
    }
    tvs = merged;
    current = chosen;
}

void Settings::load() {
    tvs.clear();
    for (int i = 0; i < MaxTvs; i++) {
        std::wstring section = L"tv" + std::to_wstring(i);
        std::string address = toUtf8(read(section, L"address"));
        if (address.empty()) continue;
        tvs.push_back({read(section, L"name"), address, toUtf8(read(section, L"id")), read(section, L"kind") == L"app"});
    }
    // Version 1.0 kept a single address.
    std::string old = toUtf8(read(L"parda", L"address"));
    if (tvs.empty() && !old.empty()) tvs.push_back({L"", old, "", false});

    current = readNumber(L"current", 0);
    if (current < 0 || current >= static_cast<int>(tvs.size())) current = 0;
    mergeSameTv();
    clientKey = toUtf8(read(L"parda", L"clientKey"));
    if (clientKey.size() != 32) clientKey = randomHex(16);
    adb = read(L"parda", L"adb");
    fps = readNumber(L"fps", fps) == 30 ? 30 : 60;
    monitor = readNumber(L"monitor", monitor);
    sound = readNumber(L"sound", sound) != 0;
    closeToTray = readNumber(L"closeToTray", closeToTray) != 0;
    hotkey = readNumber(L"hotkey", hotkey) != 0;
    preview = readNumber(L"preview", preview) != 0;
    checkUpdates = readNumber(L"checkUpdates", checkUpdates) != 0;
    trayHintShown = readNumber(L"trayHintShown", trayHintShown) != 0;
    int minutes = readNumber(L"idleMinutes", idleMinutes);
    idleMinutes = minutes == 1 || minutes == 15 ? minutes : 5;
    lastUpdateCheck = readNumber(L"lastUpdateCheck", 0);
}

void Settings::save() const {
    // Without a byte order mark Windows writes the file in the ANSI code page and loses TV names.
    if (GetFileAttributesW(path().c_str()) == INVALID_FILE_ATTRIBUTES) {
        if (FILE* file = _wfopen(path().c_str(), L"wb")) {
            fwrite("\xff\xfe", 1, 2, file);
            fclose(file);
        }
    }
    write(L"parda", L"address", L"");
    writeNumber(L"current", current);
    write(L"parda", L"clientKey", fromUtf8(clientKey));
    write(L"parda", L"adb", adb);
    writeNumber(L"fps", fps);
    writeNumber(L"monitor", monitor);
    writeNumber(L"sound", sound);
    writeNumber(L"closeToTray", closeToTray);
    writeNumber(L"hotkey", hotkey);
    writeNumber(L"preview", preview);
    writeNumber(L"checkUpdates", checkUpdates);
    writeNumber(L"trayHintShown", trayHintShown);
    writeNumber(L"idleMinutes", idleMinutes);
    writeNumber(L"lastUpdateCheck", lastUpdateCheck);
    for (int i = 0; i < MaxTvs; i++) {
        std::wstring section = L"tv" + std::to_wstring(i);
        if (i >= static_cast<int>(tvs.size())) {
            WritePrivateProfileStringW(section.c_str(), nullptr, nullptr, path().c_str());
            continue;
        }
        write(section, L"name", tvs[i].name);
        write(section, L"address", fromUtf8(tvs[i].address));
        write(section, L"id", fromUtf8(tvs[i].id));
        write(section, L"kind", tvs[i].app ? L"app" : L"adb");
    }
}
