#include "updater.h"

#include <bcrypt.h>
#include <winhttp.h>

#include <cstdio>
#include <cwchar>
#include <vector>

namespace {

constexpr wchar_t LatestUrl[] = L"https://api.github.com/repos/Abudora-0/Parda/releases/latest";
constexpr size_t MaxDownload = 64 * 1024 * 1024;

// HTTPS GET into memory. WinHTTP follows the redirect from GitHub to its file server.
bool get(const std::wstring& url, std::vector<uint8_t>& body) {
    URL_COMPONENTS parts = {sizeof(parts)};
    wchar_t host[256], path[2048];
    parts.lpszHostName = host;
    parts.dwHostNameLength = 256;
    parts.lpszUrlPath = path;
    parts.dwUrlPathLength = 2048;
    if (!WinHttpCrackUrl(url.c_str(), 0, 0, &parts) || parts.nScheme != INTERNET_SCHEME_HTTPS) return false;

    HINTERNET session = WinHttpOpen(L"Parda", WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY, nullptr, nullptr, 0);
    HINTERNET connection = session ? WinHttpConnect(session, host, parts.nPort, 0) : nullptr;
    HINTERNET request = connection ? WinHttpOpenRequest(connection, L"GET", path, nullptr, nullptr, nullptr,
                                                        WINHTTP_FLAG_SECURE)
                                   : nullptr;
    bool ok = request && WinHttpSendRequest(request, nullptr, 0, nullptr, 0, 0, 0) &&
              WinHttpReceiveResponse(request, nullptr);
    DWORD status = 0, size = sizeof(status);
    ok = ok && WinHttpQueryHeaders(request, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER, nullptr,
                                   &status, &size, nullptr) &&
         status == 200;
    while (ok) {
        uint8_t chunk[16384];
        DWORD got = 0;
        ok = WinHttpReadData(request, chunk, sizeof(chunk), &got) && body.size() + got <= MaxDownload;
        if (!ok || got == 0) break;
        body.insert(body.end(), chunk, chunk + got);
    }
    if (request) WinHttpCloseHandle(request);
    if (connection) WinHttpCloseHandle(connection);
    if (session) WinHttpCloseHandle(session);
    return ok;
}

// The text value of the first "name":"..." at or after from.
std::string field(const std::string& json, const char* name, size_t from) {
    size_t key = json.find('"' + std::string(name) + "\":", from);
    if (key == std::string::npos) return "";
    size_t start = json.find('"', json.find(':', key) + 1);
    size_t end = start == std::string::npos ? start : json.find('"', start + 1);
    return end == std::string::npos ? "" : json.substr(start + 1, end - start - 1);
}

std::string sha256(const std::vector<uint8_t>& data) {
    uint8_t digest[32];
    BCRYPT_ALG_HANDLE algorithm;
    if (BCryptOpenAlgorithmProvider(&algorithm, BCRYPT_SHA256_ALGORITHM, nullptr, 0) != 0) return "";
    bool ok = BCryptHash(algorithm, nullptr, 0, const_cast<PUCHAR>(data.data()), static_cast<ULONG>(data.size()),
                         digest, sizeof(digest)) == 0;
    BCryptCloseAlgorithmProvider(algorithm, 0);
    std::string text;
    char hex[3];
    for (uint8_t byte : digest) {
        snprintf(hex, sizeof(hex), "%02x", byte);
        text += hex;
    }
    return ok ? text : "";
}

}  // namespace

bool latestRelease(Release& release) {
    std::vector<uint8_t> body;
    if (!get(LatestUrl, body)) return false;
    std::string json(body.begin(), body.end());
    std::string tag = field(json, "tag_name", 0);
    size_t asset = json.find("\"name\":\"PardaSetup.exe\"");
    if (tag.empty() || asset == std::string::npos) return false;
    std::string digest = field(json, "digest", asset);
    release.version = fromUtf8(tag[0] == 'v' ? tag.substr(1) : tag);
    release.url = fromUtf8(field(json, "browser_download_url", asset));
    release.sha256 = digest.rfind("sha256:", 0) == 0 ? digest.substr(7) : "";
    return !release.url.empty();
}

bool isNewer(const std::wstring& version, const std::wstring& than) {
    int a[3] = {}, b[3] = {};
    swscanf(version.c_str(), L"%d.%d.%d", &a[0], &a[1], &a[2]);
    swscanf(than.c_str(), L"%d.%d.%d", &b[0], &b[1], &b[2]);
    for (int i = 0; i < 3; i++) {
        if (a[i] != b[i]) return a[i] > b[i];
    }
    return false;
}

std::wstring downloadRelease(const Release& release) {
    std::vector<uint8_t> body;
    // Never run a download that cannot be checked.
    if (release.sha256.size() != 64 || !get(release.url, body) || sha256(body) != release.sha256) return L"";
    wchar_t temp[MAX_PATH];
    GetTempPathW(MAX_PATH, temp);
    std::wstring path = std::wstring(temp) + L"PardaSetup.exe";
    FILE* file = _wfopen(path.c_str(), L"wb");
    if (!file) return L"";
    bool written = fwrite(body.data(), 1, body.size(), file) == body.size();
    fclose(file);
    return written ? path : L"";
}
