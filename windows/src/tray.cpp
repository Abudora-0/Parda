#include "tray.h"

#include <dwmapi.h>
#include <shellapi.h>
#include <windowsx.h>

#include <cwchar>

namespace {

constexpr UINT TrayMessage = WM_APP + 4;
constexpr float MenuWidth = 200, RowHeight = 36, Padding = 6;

NOTIFYICONDATAW iconData(App& app) {
    NOTIFYICONDATAW data = {};
    data.cbSize = sizeof(data);
    data.hWnd = app.window;
    data.uID = 1;
    return data;
}

struct Menu {
    Canvas canvas;
    std::vector<std::pair<std::wstring, std::function<void()>>> items;
    int hovered = -1;
};

int rowAt(HWND window, LPARAM lParam) {
    float scale = GetDpiForWindow(window) / 96.0f;
    float y = GET_Y_LPARAM(lParam) / scale - Padding;
    return y < 0 ? -1 : static_cast<int>(y / RowHeight);
}

LRESULT CALLBACK menuProc(HWND window, UINT message, WPARAM wParam, LPARAM lParam) {
    Menu* menu = reinterpret_cast<Menu*>(GetWindowLongPtrW(window, GWLP_USERDATA));
    if (!menu) return DefWindowProcW(window, message, wParam, lParam);
    switch (message) {
        case WM_PAINT: {
            PAINTSTRUCT ps;
            BeginPaint(window, &ps);
            menu->canvas.begin(color::Plum);
            for (size_t i = 0; i < menu->items.size(); i++) {
                D2D1_RECT_F row = box(Padding, Padding + i * RowHeight, MenuWidth - 2 * Padding, RowHeight);
                if (static_cast<int>(i) == menu->hovered) menu->canvas.fill(row, color::Velvet, 6);
                menu->canvas.text(menu->items[i].first, D2D1::RectF(row.left + 12, row.top, row.right, row.bottom),
                                  Font::Body, color::Ivory);
            }
            menu->canvas.end();
            EndPaint(window, &ps);
            return 0;
        }
        case WM_MOUSEMOVE: {
            int row = rowAt(window, lParam);
            if (row != menu->hovered) {
                menu->hovered = row;
                InvalidateRect(window, nullptr, FALSE);
            }
            return 0;
        }
        case WM_LBUTTONUP: {
            int row = rowAt(window, lParam);
            if (row >= 0 && row < static_cast<int>(menu->items.size())) {
                std::function<void()> action = menu->items[row].second;
                DestroyWindow(window);
                action();
            }
            return 0;
        }
        case WM_ACTIVATE:
            if (LOWORD(wParam) == WA_INACTIVE) PostMessageW(window, WM_CLOSE, 0, 0);
            return 0;
        case WM_KEYDOWN:
            if (wParam == VK_ESCAPE) DestroyWindow(window);
            return 0;
        case WM_NCDESTROY:
            SetWindowLongPtrW(window, GWLP_USERDATA, 0);
            delete menu;
            return 0;
    }
    return DefWindowProcW(window, message, wParam, lParam);
}

}  // namespace

void addTrayIcon(App& app) {
    NOTIFYICONDATAW data = iconData(app);
    data.uFlags = NIF_MESSAGE | NIF_ICON | NIF_TIP;
    data.uCallbackMessage = TrayMessage;
    data.hIcon = static_cast<HICON>(LoadImageW(GetModuleHandleW(nullptr), MAKEINTRESOURCEW(1), IMAGE_ICON,
                                               GetSystemMetrics(SM_CXSMICON), GetSystemMetrics(SM_CYSMICON),
                                               LR_SHARED));
    wcscpy(data.szTip, AppName);
    Shell_NotifyIconW(NIM_ADD, &data);
}

void removeTrayIcon(App& app) {
    NOTIFYICONDATAW data = iconData(app);
    Shell_NotifyIconW(NIM_DELETE, &data);
}

void updateTrayTip(App& app) {
    NOTIFYICONDATAW data = iconData(app);
    data.uFlags = NIF_TIP;
    wcscpy(data.szTip, app.cast->running() ? L"Parda, casting to the TV" : AppName);
    Shell_NotifyIconW(NIM_MODIFY, &data);
}

void showTrayHint(App& app) {
    NOTIFYICONDATAW data = iconData(app);
    data.uFlags = NIF_INFO;
    data.dwInfoFlags = NIIF_USER | NIIF_NOSOUND;
    wcscpy(data.szInfoTitle, L"Parda is still running");
    wcscpy(data.szInfo, L"It waits here in the tray. Right-click its icon to quit.");
    Shell_NotifyIconW(NIM_MODIFY, &data);
}

void showTrayMenu(App& app, std::function<void()> open, std::function<void()> quit) {
    static bool registered = false;
    HINSTANCE instance = GetModuleHandleW(nullptr);
    if (!registered) {
        WNDCLASSEXW type = {sizeof(type)};
        type.lpfnWndProc = menuProc;
        type.hInstance = instance;
        type.hCursor = LoadCursorW(nullptr, IDC_ARROW);
        type.lpszClassName = L"PardaMenu";
        type.style = CS_DROPSHADOW;
        registered = RegisterClassExW(&type) != 0;
    }
    Menu* menu = new Menu;
    menu->items = {{L"Open Parda", std::move(open)},
                   {app.cast->running() ? L"Stop casting" : L"Start casting", [&app] { toggleCast(app); }},
                   {L"Quit", std::move(quit)}};

    POINT at;
    GetCursorPos(&at);
    float scale = GetDpiForSystem() / 96.0f;
    int width = static_cast<int>(MenuWidth * scale);
    int height = static_cast<int>((menu->items.size() * RowHeight + 2 * Padding) * scale);
    HWND window = CreateWindowExW(WS_EX_TOPMOST | WS_EX_TOOLWINDOW, L"PardaMenu", L"", WS_POPUP,
                                  at.x - width, at.y - height, width, height, app.window, nullptr, instance,
                                  nullptr);
    if (!window || !menu->canvas.attach(window)) {
        delete menu;
        return;
    }
    DWORD rounded = 2;
    DwmSetWindowAttribute(window, 33 /* corner preference, Windows 11 */, &rounded, sizeof(rounded));
    SetWindowLongPtrW(window, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(menu));
    ShowWindow(window, SW_SHOW);
    SetForegroundWindow(window);
}
