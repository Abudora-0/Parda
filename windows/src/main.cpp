// Program entry, the borderless window, input, and the actions behind the buttons.
#include "app.h"
#include "tray.h"

#include <bcrypt.h>
#include <commdlg.h>
#include <dwmapi.h>
#include <mfapi.h>
#include <shellapi.h>
#include <shlobj.h>
#include <windowsx.h>

#include <algorithm>
#include <cstdarg>
#include <cstdio>

namespace {

constexpr UINT LinkChanged = WM_APP + 1;
constexpr UINT CastChanged = WM_APP + 2;
constexpr UINT ShowRequest = WM_APP + 3;
constexpr UINT TrayMessage = WM_APP + 4;
constexpr UINT FindDone = WM_APP + 5;
constexpr UINT TaskDone = WM_APP + 7;
constexpr UINT UpdateChecked = WM_APP + 8;
constexpr int CastHotkey = 1;
enum Timer : UINT_PTR { StatusTimer = 1, CurtainTimer, ToastTimer, PictureTimer };
constexpr wchar_t Website[] = L"https://pardacast.vercel.app";

App app;
uint16_t heldKeys[256] = {};
bool quitting = false;
UINT taskbarCreated = 0;

void redraw() {
    InvalidateRect(app.window, nullptr, FALSE);
}

// The link may have learned the TV's name, or found it at a new address.
void saveLearned() {
    if (app.settings.tvs.empty()) return;
    Tv current = app.link->tv();
    Tv& saved = app.settings.tvs[app.settings.current];
    bool same = saved.app == current.app && (!current.id.empty() ? saved.id == current.id
                                                                 : saved.address == current.address);
    bool named = saved.name.empty() && !current.name.empty();
    if (!same || (!named && saved.address == current.address)) return;
    saved.address = current.address;
    if (named) saved.name = current.name;
    app.settings.save();
}

float scaleOf(HWND window) {
    return GetDpiForWindow(window) / 96.0f;
}

void showWindow() {
    ShowWindow(app.window, IsIconic(app.window) ? SW_RESTORE : SW_SHOW);
    SetForegroundWindow(app.window);
}

void quit() {
    quitting = true;
    DestroyWindow(app.window);
}

void animateCurtain() {
    bool open = app.cast->running() && app.link->state() == Link::State::Connected;
    BOOL animations = TRUE;
    SystemParametersInfoW(SPI_GETCLIENTAREAANIMATION, 0, &animations, 0);
    if (!animations) app.curtain = open ? 1.0f : 0.0f;
    if (app.curtain != (open ? 1.0f : 0.0f)) SetTimer(app.window, CurtainTimer, 15, nullptr);
}

void stepCurtain() {
    float target = app.cast->running() && app.link->state() == Link::State::Connected ? 1.0f : 0.0f;
    app.curtain += (target - app.curtain) * 0.14f;
    if (std::abs(target - app.curtain) < 0.005f) {
        app.curtain = target;
        KillTimer(app.window, CurtainTimer);
    }
    if (app.page == Page::Cast) redraw();
}

// Ask for the TV's picture only while someone can see it.
void refreshPicture() {
    if (app.page == Page::Remote && app.settings.preview && !app.cast->running() && IsWindowVisible(app.window) &&
        !IsIconic(app.window)) {
        app.link->requestPicture();
    }
}

// The picture is out of date a moment after a key has done its work.
void pictureSoon() {
    SetTimer(app.window, PictureTimer, 600, nullptr);
}

void releaseKeys() {
    for (uint16_t& code : heldKeys) {
        if (code) app.link->key(proto::KeyUp, code);
        code = 0;
    }
}

const Hit* hitAt(float x, float y) {
    for (auto it = app.hits.rbegin(); it != app.hits.rend(); ++it) {
        if (it->contains(x, y)) return &*it;
    }
    return nullptr;
}

// Letters, Space and Backspace are left alone: they are for typing on the TV.
uint16_t keyFor(WPARAM virtualKey) {
    switch (virtualKey) {
        case VK_UP: return key::Up;
        case VK_DOWN: return key::Down;
        case VK_LEFT: return key::Left;
        case VK_RIGHT: return key::Right;
        case VK_RETURN: return key::Ok;
        case VK_ESCAPE: return key::Back;
        case VK_HOME: return key::Home;
        case VK_APPS: return key::Menu;
        default: return 0;
    }
}

std::wstring clipboardText() {
    std::wstring result;
    if (!OpenClipboard(app.window)) return result;
    HANDLE data = GetClipboardData(CF_UNICODETEXT);
    if (const wchar_t* text = data ? static_cast<const wchar_t*>(GlobalLock(data)) : nullptr) {
        result = text;
        GlobalUnlock(data);
    }
    CloseClipboard();
    result.erase(std::remove(result.begin(), result.end(), L'\r'), result.end());
    std::replace(result.begin(), result.end(), L'\n', L' ');
    if (result.size() > 500) result.resize(500);
    return result;
}

uint16_t shortcutFor(WPARAM virtualKey) {
    switch (virtualKey) {
        case VK_SPACE: return key::PlayPause;
        case VK_UP: return key::VolumeUp;
        case VK_DOWN: return key::VolumeDown;
        case 'M': return key::Mute;
        case 'F': return key::Search;
        default: return 0;
    }
}

// A remote key ends the typing. Some also leave the TV's text box behind.
void endTyping(uint16_t code) {
    app.composing = false;
    if (code == key::Ok || code == key::Back || code == key::Home || code == key::Search) app.typed.clear();
}

// Text for the TV is sent as it is typed; the box only echoes it.
void typeToTv(wchar_t c) {
    // With nothing typed, Backspace would mean Back to some TV apps and Space would pause the video.
    if (app.typed.empty() && (c == L'\b' || c == L' ')) return;
    if (c == L'\b') {
        app.typed.pop_back();
        app.link->key(proto::KeyPress, key::Delete);
    } else if (c == 22) {  // Ctrl+V
        std::wstring pasted = clipboardText();
        app.typed += pasted;
        if (!pasted.empty()) app.link->text(toUtf8(pasted));
    } else if (c >= 32) {
        static wchar_t highSurrogate = 0;
        if (IS_HIGH_SURROGATE(c)) {
            highSurrogate = c;
            return;
        }
        std::wstring character = IS_LOW_SURROGATE(c) ? std::wstring{highSurrogate, c} : std::wstring(1, c);
        app.composing = true;
        app.typed += character;
        app.link->text(toUtf8(character));
    }
}

void editAddress(wchar_t c) {
    if (c == L'\b') {
        if (!app.address.empty()) app.address.pop_back();
    } else if (c == L'\r') {
        addAddress(app);
    } else {
        std::wstring added = c == 22 ? clipboardText() : std::wstring(1, c);
        for (wchar_t a : added) {
            if ((iswalnum(a) || a == L'.' || a == L':' || a == L'-') && app.address.size() < 64) app.address += a;
        }
    }
}

void editUrl(wchar_t c) {
    if (c == L'\b') {
        if (!app.url.empty()) app.url.pop_back();
    } else if (c == L'\r') {
        openUrl(app);
    } else if (c == 22) {
        app.url += clipboardText();
    } else if (c > 32 && app.url.size() < 1000) {
        app.url += c;
    }
}

void typeCode(wchar_t c) {
    if (c == L'\b' && !app.code.empty()) app.code.pop_back();
    if (c >= L'0' && c <= L'9' && app.code.size() < 4) app.code += c;
    if (app.code.size() == 4) {
        app.link->sendCode(toUtf8(app.code));
        app.code.clear();
    }
}

LRESULT CALLBACK windowProc(HWND window, UINT message, WPARAM wParam, LPARAM lParam) {
    if (message == taskbarCreated && taskbarCreated) {
        addTrayIcon(app);
        return 0;
    }
    float x = GET_X_LPARAM(lParam) / scaleOf(window), y = GET_Y_LPARAM(lParam) / scaleOf(window);
    switch (message) {
        case WM_NCCALCSIZE:
            // The whole window is ours to draw; Windows keeps the shadow and animations.
            if (wParam) return 0;
            break;
        case WM_NCHITTEST: {
            POINT point = {GET_X_LPARAM(lParam), GET_Y_LPARAM(lParam)};
            ScreenToClient(window, &point);
            float px = point.x / scaleOf(window), py = point.y / scaleOf(window);
            return py < HeaderHeight && !hitAt(px, py) ? HTCAPTION : HTCLIENT;
        }
        case WM_PAINT: {
            PAINTSTRUCT ps;
            BeginPaint(window, &ps);
            if (app.link->pictures() != app.pictureCount) {
                app.pictureCount = app.link->pictures();
                app.picture = app.canvas.loadMemory(app.link->picture());
            }
            if (!app.logo) {
                app.logo = app.canvas.loadIcon(static_cast<HICON>(
                    LoadImageW(GetModuleHandleW(nullptr), MAKEINTRESOURCEW(1), IMAGE_ICON, 128, 128, LR_SHARED)));
            }
            if (!app.wordmark) app.wordmark = app.canvas.loadMemory(resource(106));
            paintWindow(app);
            EndPaint(window, &ps);
            return 0;
        }
        case WM_ERASEBKGND:
            return 1;
        case WM_SIZE:
            app.canvas.resize();
            return 0;
        case WM_MOUSEMOVE: {
            TRACKMOUSEEVENT track = {sizeof(track), TME_LEAVE, window, 0};
            TrackMouseEvent(&track);
            const Hit* before = hitAt(app.mouseX, app.mouseY);
            app.mouseX = x;
            app.mouseY = y;
            if (hitAt(x, y) != before) redraw();
            return 0;
        }
        case WM_MOUSELEAVE:
            if (!app.mouseDown) {
                app.mouseX = app.mouseY = -1;
                redraw();
            }
            return 0;
        case WM_LBUTTONDOWN:
        case WM_LBUTTONDBLCLK: {
            app.mouseDown = true;
            app.mouseX = app.pressX = x;
            app.mouseY = app.pressY = y;
            app.field = Field::None;
            SetCapture(window);
            // Remote keys follow the mouse button, so holding one repeats on the TV.
            if (const Hit* hit = hitAt(x, y)) {
                if (hit->key) {
                    endTyping(hit->key);
                    app.link->key(proto::KeyDown, hit->key);
                }
            }
            redraw();
            return 0;
        }
        case WM_LBUTTONUP: {
            if (!app.mouseDown) return 0;
            app.mouseDown = false;
            ReleaseCapture();
            std::function<void()> action;
            if (const Hit* hit = hitAt(app.pressX, app.pressY)) {
                if (hit->key) pictureSoon();
                if (hit->key) app.link->key(proto::KeyUp, hit->key);
                else if (hit->contains(x, y)) action = hit->click;
            }
            if (action) action();
            redraw();
            return 0;
        }
        case WM_MOUSEWHEEL:
            if (app.page == Page::Apps) {
                app.appRow += GET_WHEEL_DELTA_WPARAM(wParam) > 0 ? -1 : 1;
                redraw();
            }
            return 0;
        case WM_DROPFILES: {
            HDROP drop = reinterpret_cast<HDROP>(wParam);
            wchar_t path[MAX_PATH];
            if (DragQueryFileW(drop, 0, path, MAX_PATH)) installApk(app, path);
            DragFinish(drop);
            return 0;
        }
        case WM_KEYDOWN: {
            if (app.link->state() == Link::State::Pairing) {
                if (wParam == VK_ESCAPE) cancelPairing(app);
                return 0;
            }
            if (app.tvMenu && wParam == VK_ESCAPE) {
                app.tvMenu = false;
                redraw();
                return 0;
            }
            if (app.field == Field::Address || app.field == Field::Url) {
                if (wParam == VK_ESCAPE) {
                    app.field = Field::None;
                    redraw();
                }
                return 0;
            }
            if (GetKeyState(VK_CONTROL) < 0) {
                if (wParam >= '1' && wParam <= '4') showPage(app, static_cast<Page>(wParam - '1'));
                if (uint16_t shortcut = shortcutFor(wParam)) {
                    endTyping(shortcut);
                    app.link->key(proto::KeyPress, shortcut);
                    pictureSoon();
                }
                return 0;
            }
            uint16_t code = keyFor(wParam);
            if (code == key::Ok && app.composing) code = key::Enter;
            if (code && wParam < 256 && !(lParam & (1 << 30))) {
                if (code == key::Enter) app.typed.clear();
                endTyping(code);
                heldKeys[wParam] = code;
                app.link->key(proto::KeyDown, code);
                redraw();
            }
            return 0;
        }
        case WM_KEYUP:
            if (wParam < 256 && heldKeys[wParam]) {
                app.link->key(proto::KeyUp, heldKeys[wParam]);
                heldKeys[wParam] = 0;
                pictureSoon();
            }
            return 0;
        case WM_CHAR: {
            wchar_t c = static_cast<wchar_t>(wParam);
            if (app.link->state() == Link::State::Pairing) {
                typeCode(c);
                redraw();
                return 0;
            }
            // Ctrl shortcuts also arrive here as control characters. Alt Gr is Ctrl with Alt, and types.
            if (GetKeyState(VK_CONTROL) < 0 && GetKeyState(VK_MENU) >= 0 && c != 22) return 0;
            if (app.field == Field::Address) {
                editAddress(c);
            } else if (app.field == Field::Url) {
                editUrl(c);
            } else if (app.page == Page::Remote && hasRemote(app) && (c >= 32 || c == L'\b' || c == 22)) {
                app.field = Field::TvText;
                typeToTv(c);
                pictureSoon();
            }
            redraw();
            return 0;
        }
        case WM_KILLFOCUS:
            releaseKeys();
            return 0;
        case WM_HOTKEY:
            if (wParam == CastHotkey) toggleCast(app);
            return 0;
        case WM_TIMER:
            if (wParam == CurtainTimer) {
                stepCurtain();
            } else if (wParam == ToastTimer) {
                KillTimer(window, ToastTimer);
                app.toast.clear();
                redraw();
            } else if (wParam == PictureTimer) {
                KillTimer(window, PictureTimer);
                refreshPicture();
            } else {
                static int seconds = 0;
                if (++seconds % 4 == 0) refreshPicture();
                // Only repaint when the connection line actually changed, so idling costs nothing.
                static std::wstring shown;
                std::wstring status = statusText(app);
                if (status != shown && IsWindowVisible(window)) redraw();
                shown = status;
            }
            return 0;
        case LinkChanged: {
            app.apps = app.link->apps();
            saveLearned();
            static Link::State before = Link::State::Idle;
            if (app.link->state() == Link::State::Connected && before != Link::State::Connected) {
                app.code.clear();
                pictureSoon();
            }
            before = app.link->state();
            animateCurtain();
            redraw();
            return 0;
        }
        case CastChanged: {
            CastStats stats = app.cast->stats();
            if (stats.latencyMs) app.delays.push_back(static_cast<float>(stats.latencyMs));
            if (app.delays.size() > 60) app.delays.erase(app.delays.begin());
            animateCurtain();
            redraw();
            return 0;
        }
        case FindDone:
            redraw();
            return 0;
        case TaskDone: {
            std::wstring message;
            {
                std::lock_guard<std::mutex> lock(app.mutex);
                message = app.taskMessage;
            }
            if (message == L"update") quit();
            else showToast(app, message);
            return 0;
        }
        case UpdateChecked: {
            std::wstring version;
            bool asked;
            {
                std::lock_guard<std::mutex> lock(app.mutex);
                version = app.update.version;
                asked = app.updateAsked;
            }
            if (!version.empty()) showToast(app, L"Parda " + version + L" is ready in Settings");
            else if (asked) showToast(app, L"You have the newest version");
            redraw();
            return 0;
        }
        case QuitRequest:
            quit();
            return 0;
        case ShowRequest:
            showWindow();
            return 0;
        case TrayMessage:
            if (lParam == WM_LBUTTONUP) showWindow();
            if (lParam == WM_RBUTTONUP) showTrayMenu(app, showWindow, quit);
            return 0;
        case WM_CLOSE:
            closeWindow(app);
            return 0;
        case WM_DPICHANGED: {
            const RECT* r = reinterpret_cast<RECT*>(lParam);
            SetWindowPos(window, nullptr, r->left, r->top, r->right - r->left, r->bottom - r->top,
                         SWP_NOZORDER | SWP_NOACTIVATE);
            app.canvas.resize();
            redraw();
            return 0;
        }
        case WM_DESTROY:
            removeTrayIcon(app);
            PostQuitMessage(0);
            return 0;
    }
    return DefWindowProcW(window, message, wParam, lParam);
}

void createWindow(HINSTANCE instance) {
    WNDCLASSEXW type = {sizeof(type)};
    type.style = CS_DBLCLKS;
    type.lpfnWndProc = windowProc;
    type.hInstance = instance;
    type.hCursor = LoadCursorW(nullptr, IDC_ARROW);
    type.hIcon = static_cast<HICON>(LoadImageW(instance, MAKEINTRESOURCEW(1), IMAGE_ICON, 32, 32, LR_SHARED));
    type.hIconSm = static_cast<HICON>(LoadImageW(instance, MAKEINTRESOURCEW(1), IMAGE_ICON, 16, 16, LR_SHARED));
    type.lpszClassName = AppName;
    RegisterClassExW(&type);

    const DWORD style = WS_OVERLAPPED | WS_CAPTION | WS_SYSMENU | WS_MINIMIZEBOX;
    app.window = CreateWindowExW(0, AppName, AppName, style, CW_USEDEFAULT, CW_USEDEFAULT, 100, 100, nullptr,
                                 nullptr, instance, nullptr);
    float scale = scaleOf(app.window);
    int width = static_cast<int>(WindowWidth * scale), height = static_cast<int>(WindowHeight * scale);
    MONITORINFO monitor = {sizeof(monitor)};
    GetMonitorInfoW(MonitorFromWindow(app.window, MONITOR_DEFAULTTOPRIMARY), &monitor);
    const RECT& work = monitor.rcWork;
    SetWindowPos(app.window, nullptr, (work.left + work.right - width) / 2, (work.top + work.bottom - height) / 2,
                 width, height, SWP_NOZORDER | SWP_FRAMECHANGED);

    DragAcceptFiles(app.window, TRUE);
    MARGINS shadow = {0, 0, 0, 1};
    DwmExtendFrameIntoClientArea(app.window, &shadow);
    DWORD rounded = 2;
    DwmSetWindowAttribute(app.window, 33 /* corner preference, Windows 11 */, &rounded, sizeof(rounded));
    COLORREF border = RGB(0x45, 0x2c, 0x37);
    DwmSetWindowAttribute(app.window, 34 /* border color, Windows 11 */, &border, sizeof(border));
}

}  // namespace

void showPage(App& a, Page page) {
    a.page = page;
    a.field = Field::None;
    a.tvMenu = false;
    animateCurtain();
    pictureSoon();
    redraw();
}

void showToast(App& a, const std::wstring& message) {
    a.toast = message;
    SetTimer(a.window, ToastTimer, 3500, nullptr);
    redraw();
}

void toggleCast(App& a) {
    if (a.cast->running()) {
        a.cast->stop();
        a.audio->stop();
        pictureSoon();
    } else if (a.settings.tvs.empty()) {
        showPage(a, Page::Settings);
    } else {
        a.delays.clear();
        a.cast->start(a.settings.fps, a.settings.fps == 60 ? 8000000 : 5000000, a.settings.monitor);
        if (a.settings.sound) a.audio->start();
    }
    updateTrayTip(a);
    animateCurtain();
    redraw();
}

void restartCast(App& a) {
    if (!a.cast->running()) return;
    toggleCast(a);
    toggleCast(a);
}

void setFps(App& a, int fps) {
    if (fps == a.settings.fps) return;
    a.settings.fps = fps;
    a.settings.save();
    restartCast(a);
}

void setMonitor(App& a, int monitor) {
    if (monitor == a.settings.monitor) return;
    a.settings.monitor = monitor;
    a.settings.save();
    restartCast(a);
}

void toggleSound(App& a) {
    a.settings.sound = !a.settings.sound;
    a.settings.save();
    if (!a.cast->running()) return;
    if (a.settings.sound) a.audio->start();
    else a.audio->stop();
}

void launchApp(App& a, const TvApp& tv) {
    a.link->launch(tv.component);
    showToast(a, L"Opening " + fromUtf8(tv.label) + L" on the TV");
}

void openUrl(App& a) {
    std::wstring url = a.url;
    if (url.empty()) return;
    if (url.find(L"://") == std::wstring::npos) url = L"https://" + url;
    a.link->openAddress(toUtf8(url));
    a.url.clear();
    a.field = Field::None;
    showToast(a, L"Opening the link on the TV");
}

void useTv(App& a, const Tv& tv) {
    if (a.cast->running()) toggleCast(a);
    a.settings.choose(tv);
    a.settings.save();
    a.field = Field::None;
    a.apps.clear();
    a.picture.Reset();
    a.link->setTv(a.settings.tv());
    redraw();
}

void forgetTv(App& a, int index) {
    bool current = index == a.settings.current;
    if (current && a.cast->running()) toggleCast(a);
    a.settings.forget(index);
    a.settings.save();
    if (current) {
        a.apps.clear();
        a.picture.Reset();
        a.link->setTv(a.settings.tv());
    }
    redraw();
}

void addAddress(App& a) {
    std::string address = toUtf8(a.address);
    if (address.empty()) return;
    if (address.find(':') == std::string::npos) address += ":5555";
    a.address.clear();
    // A Parda app answers on its own port; anything else is taken to be ADB.
    bool isApp = address.compare(address.size() - 6, 6, ":47801") == 0;
    useTv(a, {L"", address, "", isApp});
}

void findTv(App& a) {
    a.finder.start(a.window, FindDone);
    redraw();
}

void cancelPairing(App& a) {
    a.code.clear();
    a.link->rest();
    redraw();
}

namespace {

// Runs one slow job off the window thread; its message is shown when it finishes.
void runTask(App& a, const std::wstring& starting, std::function<std::wstring()> work) {
    if (a.busy) {
        showToast(a, L"Still working on the last one");
        return;
    }
    if (a.task.joinable()) a.task.join();
    a.busy = true;
    if (!starting.empty()) showToast(a, starting);
    a.task = std::thread([&a, work] {
        std::wstring message = work();
        {
            std::lock_guard<std::mutex> lock(a.mutex);
            a.taskMessage = message;
        }
        a.busy = false;
        PostMessageW(a.window, TaskDone, 0, 0);
    });
}

std::wstring picturesFolder() {
    PWSTR path = nullptr;
    std::wstring folder;
    if (SUCCEEDED(SHGetKnownFolderPath(FOLDERID_Pictures, 0, nullptr, &path))) folder = std::wstring(path) + L"\\Parda";
    CoTaskMemFree(path);
    CreateDirectoryW(folder.c_str(), nullptr);
    return folder;
}

}  // namespace

void savePicture(App& a) {
    SYSTEMTIME now;
    GetLocalTime(&now);
    wchar_t name[64];
    swprintf(name, 64, L"\\TV %04d-%02d-%02d %02d%02d%02d.png", now.wYear, now.wMonth, now.wDay, now.wHour, now.wMinute,
             now.wSecond);
    std::wstring file = picturesFolder() + name;
    runTask(a, L"", [&a, file]() -> std::wstring {
        const std::wstring remote = L"/data/local/tmp/parda-shot.png";
        bool ok = a.link->adbCommand(L"shell screencap -p " + remote, 15000) &&
                  a.link->adbCommand(L"pull " + remote + L" \"" + file + L"\"", 15000);
        a.link->adbCommand(L"shell rm " + remote, 5000);
        return ok ? L"Saved to Pictures\\Parda" : L"Could not take the screenshot";
    });
}

void installApk(App& a, const std::wstring& path) {
    bool apk = path.size() > 4 && _wcsicmp(path.c_str() + path.size() - 4, L".apk") == 0;
    if (!apk) {
        showToast(a, L"Only APK files can be installed");
        return;
    }
    if (a.link->state() != Link::State::Connected || a.link->tv().app) {
        showToast(a, L"Installing needs a connected TV with ADB debugging");
        return;
    }
    runTask(a, L"Installing on the TV", [&a, path]() -> std::wstring {
        return a.link->adbCommand(L"install -r \"" + path + L"\"", 180000) ? L"Installed on the TV"
                                                                          : L"The TV refused that file";
    });
}

void installTvApp(App& a) {
    installApk(a, assetPath(L"parda-tv.apk"));
}

void pickApk(App& a) {
    wchar_t path[MAX_PATH] = L"";
    OPENFILENAMEW dialog = {sizeof(dialog)};
    dialog.hwndOwner = a.window;
    dialog.lpstrFilter = L"Android apps (*.apk)\0*.apk\0";
    dialog.lpstrFile = path;
    dialog.nMaxFile = MAX_PATH;
    dialog.Flags = OFN_FILEMUSTEXIST | OFN_NOCHANGEDIR;
    if (GetOpenFileNameW(&dialog)) installApk(a, path);
}

void toggleTray(App& a) {
    a.settings.closeToTray = !a.settings.closeToTray;
    a.settings.save();
}

void toggleHotkey(App& a) {
    a.settings.hotkey = !a.settings.hotkey;
    a.settings.save();
    a.hotkeyTaken = false;
    UnregisterHotKey(a.window, CastHotkey);
    if (a.settings.hotkey) {
        a.hotkeyTaken = !RegisterHotKey(a.window, CastHotkey, MOD_CONTROL | MOD_ALT | MOD_NOREPEAT, 'T');
    }
}

void togglePreview(App& a) {
    a.settings.preview = !a.settings.preview;
    a.settings.save();
}

void toggleUpdates(App& a) {
    a.settings.checkUpdates = !a.settings.checkUpdates;
    a.settings.save();
}

void setIdleMinutes(App& a, int minutes) {
    a.settings.idleMinutes = minutes;
    a.settings.save();
    a.link->setIdleMinutes(minutes);
}

void checkForUpdates(App& a, bool asked) {
    if (a.checking) return;
    if (a.updateCheck.joinable()) a.updateCheck.join();
    a.checking = true;
    {
        std::lock_guard<std::mutex> lock(a.mutex);
        a.updateAsked = asked;
    }
    a.updateCheck = std::thread([&a] {
        Release release;
        bool newer = latestRelease(release) && isNewer(release.version, AppVersion);
        {
            std::lock_guard<std::mutex> lock(a.mutex);
            a.update = newer ? release : Release{};
        }
        a.checking = false;
        PostMessageW(a.window, UpdateChecked, 0, 0);
    });
}

void applyUpdate(App& a) {
    Release release;
    {
        std::lock_guard<std::mutex> lock(a.mutex);
        release = a.update;
    }
    runTask(a, L"Downloading Parda " + release.version, [release]() -> std::wstring {
        std::wstring setup = downloadRelease(release);
        if (setup.empty()) return L"The update could not be downloaded";
        HINSTANCE started = ShellExecuteW(nullptr, L"open", setup.c_str(), L"--update", nullptr, SW_SHOWNORMAL);
        return reinterpret_cast<INT_PTR>(started) > 32 ? L"update" : L"The update could not start";
    });
}

void openLog() {
    ShellExecuteW(nullptr, L"open", L"notepad.exe", (L"\"" + exeDir() + L"parda.log\"").c_str(), nullptr,
                  SW_SHOWNORMAL);
}

void openWebsite() {
    ShellExecuteW(nullptr, L"open", Website, nullptr, nullptr, SW_SHOWNORMAL);
}

void openSetupGuide() {
    std::wstring page = std::wstring(Website) + L"/setup";
    ShellExecuteW(nullptr, L"open", page.c_str(), nullptr, nullptr, SW_SHOWNORMAL);
}

void minimizeWindow(App& a) {
    releaseKeys();
    ShowWindow(a.window, SW_MINIMIZE);
}

void closeWindow(App& a) {
    if (quitting || !a.settings.closeToTray) {
        quit();
        return;
    }
    releaseKeys();
    a.mouseX = a.mouseY = -1;
    ShowWindow(a.window, SW_HIDE);
    if (!a.settings.trayHintShown) {
        showTrayHint(a);
        a.settings.trayHintShown = true;
        a.settings.save();
    }
}

std::wstring exeDir() {
    wchar_t path[MAX_PATH];
    GetModuleFileNameW(nullptr, path, MAX_PATH);
    std::wstring full = path;
    return full.substr(0, full.find_last_of(L'\\') + 1);
}

uint64_t nowUs() {
    static const uint64_t frequency = [] {
        LARGE_INTEGER f;
        QueryPerformanceFrequency(&f);
        return static_cast<uint64_t>(f.QuadPart);
    }();
    LARGE_INTEGER counter;
    QueryPerformanceCounter(&counter);
    uint64_t ticks = counter.QuadPart;
    return ticks / frequency * 1000000 + ticks % frequency * 1000000 / frequency;
}

void logLine(const char* format, ...) {
    static const std::wstring path = exeDir() + L"parda.log";
    static bool first = true;
    FILE* file = _wfopen(path.c_str(), first ? L"w" : L"a");
    if (!file) return;
    first = false;
    SYSTEMTIME time;
    GetLocalTime(&time);
    fprintf(file, "%02d:%02d:%02d ", time.wHour, time.wMinute, time.wSecond);
    va_list args;
    va_start(args, format);
    vfprintf(file, format, args);
    va_end(args);
    fputc('\n', file);
    fclose(file);
}

std::string toUtf8(const std::wstring& text) {
    int size = WideCharToMultiByte(CP_UTF8, 0, text.data(), text.size(), nullptr, 0, nullptr, nullptr);
    std::string result(size, '\0');
    WideCharToMultiByte(CP_UTF8, 0, text.data(), text.size(), &result[0], size, nullptr, nullptr);
    return result;
}

std::string randomHex(int bytes) {
    std::vector<uint8_t> random(bytes);
    if (BCryptGenRandom(nullptr, random.data(), bytes, BCRYPT_USE_SYSTEM_PREFERRED_RNG) != 0) return "";
    std::string text;
    char hex[3];
    for (uint8_t byte : random) {
        snprintf(hex, sizeof(hex), "%02x", byte);
        text += hex;
    }
    return text;
}

std::wstring fromUtf8(const std::string& text) {
    int size = MultiByteToWideChar(CP_UTF8, 0, text.data(), text.size(), nullptr, 0);
    std::wstring result(size, L'\0');
    MultiByteToWideChar(CP_UTF8, 0, text.data(), text.size(), &result[0], size);
    return result;
}

int WINAPI wWinMain(HINSTANCE instance, HINSTANCE, PWSTR commandLine, int show) {
    CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED);
    if (runSetup(commandLine)) return 0;

    CreateMutexW(nullptr, TRUE, L"parda-single-instance");
    if (GetLastError() == ERROR_ALREADY_EXISTS) {
        if (HWND other = FindWindowW(AppName, nullptr)) {
            AllowSetForegroundWindow(ASFW_ANY);
            PostMessageW(other, ShowRequest, 0, 0);
        }
        return 0;
    }

    WSADATA sockets;
    WSAStartup(MAKEWORD(2, 2), &sockets);
    MFStartup(MF_VERSION, MFSTARTUP_LITE);

    app.settings.load();
    std::wstring adb = app.settings.adb.empty() ? assetPath(L"adb.exe") : app.settings.adb;
    app.link = std::make_unique<Link>(adb, assetPath(L"parda.jar"), app.settings.clientKey);
    app.link->setIdleMinutes(app.settings.idleMinutes);
    app.cast = std::make_unique<Cast>(*app.link);
    app.audio = std::make_unique<Audio>(*app.link);
    app.settings.save();

    taskbarCreated = RegisterWindowMessageW(L"TaskbarCreated");
    createWindow(instance);
    if (!app.canvas.attach(app.window)) return 1;
    if (app.settings.hotkey) {
        app.hotkeyTaken = !RegisterHotKey(app.window, CastHotkey, MOD_CONTROL | MOD_ALT | MOD_NOREPEAT, 'T');
    }
    app.link->setNotify(app.window, LinkChanged);
    app.cast->setNotify(app.window, CastChanged);
    addTrayIcon(app);
    ShowWindow(app.window, show);
    SetTimer(app.window, StatusTimer, 1000, nullptr);
    if (app.settings.tvs.empty()) {
        showPage(app, Page::Settings);
        findTv(app);
    } else {
        app.link->setTv(app.settings.tv());
    }
    if (wcsstr(commandLine, L"--installed")) showToast(app, L"Parda is installed");
    if (wcsstr(commandLine, L"--cast")) {
        showPage(app, Page::Cast);
        toggleCast(app);
    }
    FILETIME now;
    GetSystemTimeAsFileTime(&now);
    int today = static_cast<int>(((static_cast<uint64_t>(now.dwHighDateTime) << 32 | now.dwLowDateTime) /
                                  10000000) / 86400);
    if (app.settings.checkUpdates && today != app.settings.lastUpdateCheck) {
        app.settings.lastUpdateCheck = today;
        app.settings.save();
        checkForUpdates(app, false);
    }

    MSG message;
    while (GetMessageW(&message, nullptr, 0, 0) > 0) {
        TranslateMessage(&message);
        DispatchMessageW(&message);
    }

    if (app.task.joinable()) app.task.join();
    if (app.updateCheck.joinable()) app.updateCheck.join();
    app.cast.reset();
    app.audio.reset();
    app.link.reset();
    MFShutdown();
    CoUninitialize();
    WSACleanup();
    return 0;
}
