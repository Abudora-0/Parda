#pragma once

#include "audio.h"
#include "canvas.h"
#include "cast.h"
#include "finder.h"
#include "link.h"
#include "settings.h"
#include "setup.h"
#include "updater.h"

#include <atomic>
#include <functional>
#include <map>
#include <memory>
#include <mutex>
#include <thread>
#include <vector>

constexpr float WindowWidth = 1040, WindowHeight = 640, HeaderHeight = 64;

// Android key codes.
namespace key {
constexpr uint16_t Home = 3, Back = 4, Up = 19, Down = 20, Left = 21, Right = 22, Ok = 23, VolumeUp = 24,
                   VolumeDown = 25, Enter = 66, Delete = 67, Menu = 82, PlayPause = 85, Rewind = 89,
                   Forward = 90, Search = 84, Mute = 164;
}

enum class Page { Remote, Cast, Apps, Settings };
enum class Field { None, TvText, Address, Url };

// Something clickable, rebuilt on every paint so layout lives in one place.
struct Hit {
    D2D1_RECT_F area{};
    // Round buttons and d-pad slices set outer and are tested against the ring instead.
    float x = 0, y = 0, inner = 0, outer = 0, from = 0, sweep = 360;
    std::function<void()> click;
    uint16_t key = 0;  // a remote key: down on press, up on release

    bool contains(float px, float py) const;
};

struct App {
    Settings settings;
    std::unique_ptr<Link> link;
    std::unique_ptr<Cast> cast;
    std::unique_ptr<Audio> audio;
    Finder finder;
    Canvas canvas;
    HWND window = nullptr;

    Page page = Page::Remote;
    Field field = Field::None;
    std::wstring typed, address, url, code;  // code: the pairing digits typed so far
    bool composing = false;                   // typing on the TV, so Enter submits instead of pressing OK
    std::vector<TvApp> apps;
    std::map<std::string, Canvas::Image> icons;
    Canvas::Image logo, wordmark, picture;
    unsigned pictureCount = 0;  // of the picture currently decoded
    std::vector<float> delays;  // recent cast latencies, for the graph
    std::wstring toast;
    float curtain = 0;  // 0 closed, 1 open
    int appRow = 0;     // first row shown on the Apps page
    bool tvMenu = false;

    std::vector<Hit> hits;
    float mouseX = -1, mouseY = -1, pressX = -1, pressY = -1;
    bool mouseDown = false;
    bool hotkeyTaken = false;

    // One slow job (installing, saving a picture, updating) runs at a time.
    std::thread task, updateCheck;
    std::atomic<bool> busy{false}, checking{false};
    std::mutex mutex;  // guards the results below
    std::wstring taskMessage;
    Release update;  // version is empty unless a newer one was found
    bool updateAsked = false;
};

void paintWindow(App& app);
std::wstring statusText(const App& app);

// Actions the pages trigger.
void showPage(App& app, Page page);
void toggleCast(App& app);
void setFps(App& app, int fps);
void setMonitor(App& app, int monitor);
void toggleSound(App& app);
void launchApp(App& app, const TvApp& tv);
void openUrl(App& app);
void useTv(App& app, const Tv& tv);
void forgetTv(App& app, int index);
void addAddress(App& app);
void findTv(App& app);
void savePicture(App& app);
void installTvApp(App& app);
void installApk(App& app, const std::wstring& path);
void pickApk(App& app);
void toggleTray(App& app);
void toggleHotkey(App& app);
void togglePreview(App& app);
void toggleUpdates(App& app);
void setIdleMinutes(App& app, int minutes);
void checkForUpdates(App& app, bool asked);
void applyUpdate(App& app);
void cancelPairing(App& app);
void showToast(App& app, const std::wstring& message);
void openLog();
void openWebsite();
void openSetupGuide();
bool hasRemote(const App& app);
void minimizeWindow(App& app);
void closeWindow(App& app);
