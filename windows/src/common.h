#pragma once

#include <winsock2.h>
#include <windows.h>

#include <cstdint>
#include <string>

// Message types, described in docs/protocol.md.
namespace proto {
constexpr uint8_t Key = 0x01, Text = 0x02, Launch = 0x03, ListApps = 0x04, Ping = 0x05, Icons = 0x06, Join = 0x07,
                  Code = 0x08, Screen = 0x09, Open = 0x0A;
constexpr uint8_t VideoStart = 0x10, VideoFrame = 0x11, VideoStop = 0x12;
constexpr uint8_t AudioStart = 0x20, AudioData = 0x21, AudioStop = 0x22;
constexpr uint8_t Hello = 0x81, Pong = 0x82, Apps = 0x83, FrameDone = 0x84, Error = 0x85, Icon = 0x86,
                  NeedCode = 0x87, Picture = 0x89;
constexpr uint8_t KeyDown = 0, KeyUp = 1, KeyPress = 2;
constexpr uint8_t Remote = 1, AppList = 2, Preview = 4;  // Hello features
}  // namespace proto

// A TV that can be connected to: one running the Parda app, or one with ADB debugging on.
struct Tv {
    std::wstring name;
    std::string address;  // host:port
    std::string id;       // Parda app TVs only; finds the TV again after its address changes
    bool app = false;
};

// One TV can be reached through its app and through ADB, on different ports.
inline std::string hostOf(const std::string& address) {
    return address.substr(0, address.rfind(':'));
}

void logLine(const char* format, ...);
std::wstring exeDir();
uint64_t nowUs();
std::string toUtf8(const std::wstring& text);
std::wstring fromUtf8(const std::string& text);
std::string randomHex(int bytes);

inline void putBig(uint8_t* out, uint64_t value, int bytes) {
    for (int i = bytes - 1; i >= 0; i--, value >>= 8) out[i] = static_cast<uint8_t>(value);
}

inline uint64_t getBig(const uint8_t* in, int bytes) {
    uint64_t value = 0;
    for (int i = 0; i < bytes; i++) value = value << 8 | in[i];
    return value;
}
