#include "setup.h"

#include <shlobj.h>
#include <tlhelp32.h>
#include <wrl/client.h>

#include <cstdio>
#include <cwchar>
#include <cwctype>

using Microsoft::WRL::ComPtr;

namespace {

// Resource ids in app.rc.
const struct {
    int id;
    const wchar_t* name;
} Assets[] = {{101, L"parda.jar"}, {102, L"parda-tv.apk"}, {103, L"adb.exe"},
              {104, L"AdbWinApi.dll"}, {105, L"AdbWinUsbApi.dll"}};

constexpr wchar_t UninstallKey[] = L"Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\Parda";

bool exists(const std::wstring& path) {
    return GetFileAttributesW(path.c_str()) != INVALID_FILE_ATTRIBUTES;
}

std::wstring knownFolder(const KNOWNFOLDERID& id) {
    PWSTR path = nullptr;
    std::wstring result;
    if (SUCCEEDED(SHGetKnownFolderPath(id, 0, nullptr, &path))) result = path;
    CoTaskMemFree(path);
    return result;
}

std::wstring installDir() {
    return knownFolder(FOLDERID_LocalAppData) + L"\\Programs\\Parda\\";
}

bool writeResource(int id, const std::wstring& path) {
    std::vector<uint8_t> data = resource(id);
    if (data.empty()) return false;
    FILE* file = _wfopen(path.c_str(), L"wb");
    if (!file) return false;
    bool ok = fwrite(data.data(), 1, data.size(), file) == data.size();
    fclose(file);
    return ok;
}

// Ends Parda (politely first) and anything else still running from the install folder, such as
// an adb server it started.
void stopRunning() {
    if (HWND window = FindWindowW(AppName, nullptr)) {
        PostMessageW(window, QuitRequest, 0, 0);
        for (int i = 0; i < 30 && FindWindowW(AppName, nullptr); i++) Sleep(100);
    }
    std::wstring folder = installDir();
    HANDLE snapshot = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    PROCESSENTRY32W entry = {sizeof(entry)};
    for (BOOL more = Process32FirstW(snapshot, &entry); more; more = Process32NextW(snapshot, &entry)) {
        if (entry.th32ProcessID == GetCurrentProcessId()) continue;
        HANDLE process = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION | PROCESS_TERMINATE | SYNCHRONIZE, FALSE,
                                     entry.th32ProcessID);
        if (!process) continue;
        wchar_t path[MAX_PATH];
        DWORD length = MAX_PATH;
        if (QueryFullProcessImageNameW(process, 0, path, &length) &&
            _wcsnicmp(path, folder.c_str(), folder.size()) == 0) {
            TerminateProcess(process, 0);
            WaitForSingleObject(process, 3000);
        }
        CloseHandle(process);
    }
    CloseHandle(snapshot);
}

void createShortcut(const std::wstring& link, const std::wstring& target) {
    ComPtr<IShellLinkW> shortcut;
    ComPtr<IPersistFile> file;
    if (FAILED(CoCreateInstance(CLSID_ShellLink, nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&shortcut)))) return;
    shortcut->SetPath(target.c_str());
    shortcut->SetWorkingDirectory(installDir().c_str());
    shortcut->SetDescription(L"Remote and screen casting for your TV");
    if (SUCCEEDED(shortcut.As(&file))) file->Save(link.c_str(), TRUE);
}

std::wstring startMenuLink() {
    return knownFolder(FOLDERID_Programs) + L"\\Parda.lnk";
}

std::wstring desktopLink() {
    return knownFolder(FOLDERID_Desktop) + L"\\Parda.lnk";
}

void registerUninstall(const std::wstring& exe) {
    HKEY key;
    if (RegCreateKeyExW(HKEY_CURRENT_USER, UninstallKey, 0, nullptr, 0, KEY_WRITE, nullptr, &key, nullptr) != 0) {
        return;
    }
    const std::pair<const wchar_t*, std::wstring> values[] = {
        {L"DisplayName", AppName},
        {L"DisplayVersion", AppVersion},
        {L"DisplayIcon", exe},
        {L"Publisher", L"Abudora"},
        {L"InstallLocation", installDir()},
        {L"UninstallString", L"\"" + exe + L"\" --uninstall"},
    };
    for (const auto& value : values) {
        RegSetValueExW(key, value.first, 0, REG_SZ, reinterpret_cast<const BYTE*>(value.second.c_str()),
                       static_cast<DWORD>((value.second.size() + 1) * sizeof(wchar_t)));
    }
    DWORD one = 1, kilobytes = 0;
    WIN32_FILE_ATTRIBUTE_DATA info;
    if (GetFileAttributesExW(exe.c_str(), GetFileExInfoStandard, &info)) kilobytes = info.nFileSizeLow / 1024 * 2;
    RegSetValueExW(key, L"NoModify", 0, REG_DWORD, reinterpret_cast<const BYTE*>(&one), sizeof(one));
    RegSetValueExW(key, L"NoRepair", 0, REG_DWORD, reinterpret_cast<const BYTE*>(&one), sizeof(one));
    RegSetValueExW(key, L"EstimatedSize", 0, REG_DWORD, reinterpret_cast<const BYTE*>(&kilobytes),
                   sizeof(kilobytes));
    RegCloseKey(key);
}

void start(std::wstring commandLine) {
    STARTUPINFOW startup = {sizeof(startup)};
    PROCESS_INFORMATION process = {};
    if (CreateProcessW(nullptr, &commandLine[0], nullptr, nullptr, FALSE, CREATE_NO_WINDOW, nullptr, nullptr,
                       &startup, &process)) {
        CloseHandle(process.hThread);
        CloseHandle(process.hProcess);
    }
}

bool install() {
    wchar_t self[MAX_PATH];
    GetModuleFileNameW(nullptr, self, MAX_PATH);
    std::wstring dir = installDir();
    std::wstring exe = dir + L"Parda.exe";

    stopRunning();
    SHCreateDirectoryExW(nullptr, dir.c_str(), nullptr);
    if (_wcsicmp(self, exe.c_str()) != 0 && !CopyFileW(self, exe.c_str(), FALSE)) return false;
    for (const auto& asset : Assets) {
        if (!writeResource(asset.id, dir + asset.name)) return false;
    }
    createShortcut(startMenuLink(), exe);
    createShortcut(desktopLink(), exe);
    registerUninstall(exe);
    return true;
}

void uninstall() {
    stopRunning();
    DeleteFileW(startMenuLink().c_str());
    DeleteFileW(desktopLink().c_str());
    RegDeleteKeyW(HKEY_CURRENT_USER, UninstallKey);
    std::wstring dir = installDir();
    dir.pop_back();
    // This exe is inside the folder, so a short-lived command removes it after we exit.
    start(L"cmd.exe /c ping -n 3 127.0.0.1 >nul & rmdir /s /q \"" + dir + L"\"");
}

// Whole words only: a substring test reads --installed as --install.
bool hasFlag(const std::wstring& commandLine, const wchar_t* flag) {
    size_t length = wcslen(flag);
    for (size_t at = commandLine.find(flag); at != std::wstring::npos; at = commandLine.find(flag, at + length)) {
        wchar_t next = commandLine[at + length];
        if ((at == 0 || commandLine[at - 1] == L' ') && (next == L'\0' || next == L' ')) return true;
    }
    return false;
}

}  // namespace

std::vector<uint8_t> resource(int id) {
    HRSRC found = FindResourceW(nullptr, MAKEINTRESOURCEW(id), RT_RCDATA);
    if (!found) return {};
    auto* bytes = static_cast<const uint8_t*>(LockResource(LoadResource(nullptr, found)));
    return std::vector<uint8_t>(bytes, bytes + SizeofResource(nullptr, found));
}

std::wstring assetPath(const wchar_t* name) {
    std::wstring beside = exeDir() + name;
    if (exists(beside)) return beside;
    std::wstring folder = knownFolder(FOLDERID_LocalAppData) + L"\\Parda\\" + AppVersion + L"\\";
    std::wstring path = folder + name;
    if (exists(path)) return path;
    SHCreateDirectoryExW(nullptr, folder.c_str(), nullptr);
    for (const auto& asset : Assets) {
        if (!exists(folder + asset.name)) writeResource(asset.id, folder + asset.name);
    }
    return path;
}

bool runSetup(const std::wstring& commandLine) {
    if (hasFlag(commandLine, L"--uninstall")) {
        uninstall();
        return true;
    }
    wchar_t self[MAX_PATH];
    GetModuleFileNameW(nullptr, self, MAX_PATH);
    std::wstring name = self;
    name = name.substr(name.find_last_of(L'\\') + 1);
    bool setup = _wcsnicmp(name.c_str(), L"PardaSetup", 10) == 0 ||
                 hasFlag(commandLine, L"--install") || hasFlag(commandLine, L"--update");
    if (!setup) return false;
    if (install()) {
        if (!hasFlag(commandLine, L"--quiet")) {
            start(L"\"" + installDir() + L"Parda.exe\" --installed");
        }
    } else {
        MessageBoxW(nullptr, L"Parda could not be installed. Close Parda and try again.", AppName, MB_ICONERROR);
    }
    return true;
}
