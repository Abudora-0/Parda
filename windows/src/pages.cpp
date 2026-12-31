// Everything drawn in the main window: the top bar, the four pages and the overlays.
#include "app.h"

#include <algorithm>
#include <cmath>
#include <cwchar>

bool Hit::contains(float px, float py) const {
    if (outer > 0) {
        float dx = px - x, dy = py - y;
        float distance = std::sqrt(dx * dx + dy * dy);
        if (distance < inner || distance > outer) return false;
        float angle = std::atan2(dy, dx) * 180 / 3.14159265f;
        float turned = std::fmod(angle - from + 720, 360.0f);
        return turned <= sweep;
    }
    return px >= area.left && px < area.right && py >= area.top && py < area.bottom;
}

namespace {

namespace glyph {
constexpr wchar_t Tv = 0xE7F4, Apps = 0xF0E2, Settings = 0xE713, Back = 0xE72B, Home = 0xE80F, Menu = 0xE700,
                  Rewind = 0xEB9E, Forward = 0xEB9D, Play = 0xE768, Pause = 0xE769, Volume = 0xE767, Mute = 0xE74F,
                  Minus = 0xE738, Plus = 0xE710, Up = 0xE70E, Down = 0xE70D, Left = 0xE76B, Right = 0xE76C,
                  Minimize = 0xE921, Close = 0xE8BB, Search = 0xE721, Stop = 0xE71A, Check = 0xE73E,
                  Camera = 0xE722, Package = 0xE7B8, Remove = 0xE711;
}

constexpr uint32_t Gold = 0xffbc57, GoldDown = 0xd18f2c;

struct State {
    bool hover, down;
};

State add(App& app, Hit hit) {
    State state = {hit.contains(app.mouseX, app.mouseY), false};
    state.down = app.mouseDown && hit.contains(app.pressX, app.pressY) && (state.hover || hit.key);
    app.hits.push_back(std::move(hit));
    return state;
}

State addRect(App& app, const D2D1_RECT_F& area, std::function<void()> click) {
    Hit hit;
    hit.area = area;
    hit.click = std::move(click);
    return add(app, std::move(hit));
}

State addKey(App& app, float x, float y, float radius, uint16_t code) {
    Hit hit;
    hit.x = x;
    hit.y = y;
    hit.outer = radius;
    hit.key = code;
    return add(app, std::move(hit));
}

uint32_t shade(const State& state) {
    return state.down ? color::Velvet : state.hover ? color::Hover : color::Raised;
}

D2D1_RECT_F shrink(const D2D1_RECT_F& area, float by) {
    return D2D1::RectF(area.left + by, area.top + by, area.right - by, area.bottom - by);
}

// The mark used for the remote, which the icon font lacks.
void remoteGlyph(Canvas& g, float x, float y, uint32_t tint) {
    g.outline(box(x - 5, y - 9, 10, 18), tint, 4, 1.4f);
    g.circle(x, y - 3.5f, 2, tint);
    g.circle(x, y + 4, 1.2f, tint);
}

void primaryButton(App& app, const D2D1_RECT_F& area, const std::wstring& label, wchar_t icon,
                   std::function<void()> click) {
    Canvas& g = app.canvas;
    State state = addRect(app, area, std::move(click));
    g.gradient(area, state.down ? GoldDown : state.hover ? 0xffc86e : Gold,
               state.down ? GoldDown : state.hover ? Gold : color::Marigold, 12);
    float width = g.textWidth(label, Font::Label);
    float left = (area.left + area.right - width - (icon ? 26 : 0)) / 2;
    if (icon) g.icon(icon, left + 8, (area.top + area.bottom) / 2, 16, color::Ink);
    g.text(label, D2D1::RectF(left + (icon ? 26 : 0), area.top, area.right, area.bottom), Font::Label, color::Ink);
}

void plainButton(App& app, const D2D1_RECT_F& area, const std::wstring& label, std::function<void()> click,
                 wchar_t icon = 0) {
    Canvas& g = app.canvas;
    State state = addRect(app, area, std::move(click));
    g.fill(area, shade(state), 10);
    float width = g.textWidth(label, Font::Label);
    float left = (area.left + area.right - width - (icon ? 24 : 0)) / 2;
    if (icon) g.icon(icon, left + 7, (area.top + area.bottom) / 2, 14, color::Ivory);
    g.text(label, D2D1::RectF(left + (icon ? 24 : 0), area.top, area.right, area.bottom), Font::Label, color::Ivory);
}

void segmented(App& app, float x, float y, float width, const std::vector<std::wstring>& options, int chosen,
               std::function<void(int)> pick) {
    Canvas& g = app.canvas;
    float each = width / options.size();
    g.fill(box(x, y, width, 34), color::Plum, 10);
    for (size_t i = 0; i < options.size(); i++) {
        D2D1_RECT_F area = box(x + i * each + 3, y + 3, each - 6, 28);
        int index = static_cast<int>(i);
        State state = addRect(app, area, [pick, index] { pick(index); });
        if (index == chosen) {
            g.fill(area, color::Velvet, 8);
        } else if (state.hover) {
            g.fill(area, color::Raised, 8);
        }
        g.text(options[i], area, Font::Small, index == chosen ? color::Ivory : color::Muted, Align::Center);
    }
}

// A labelled on/off switch. The whole row is clickable.
void toggle(App& app, const D2D1_RECT_F& row, const std::wstring& label, bool on, std::function<void()> click) {
    Canvas& g = app.canvas;
    State state = addRect(app, row, std::move(click));
    g.text(label, row, Font::Body, color::Ivory);
    float middle = (row.top + row.bottom) / 2;
    D2D1_RECT_F track = box(row.right - 40, middle - 11, 40, 22);
    g.fill(track, on ? color::Marigold : state.hover ? color::Hover : color::Raised, 11);
    g.circle(on ? track.right - 11 : track.left + 11, middle, 7, on ? color::Ink : color::Muted);
}

void textField(App& app, const D2D1_RECT_F& area, const std::wstring& value, const wchar_t* placeholder,
               Field field) {
    Canvas& g = app.canvas;
    State state = addRect(app, area, [&app, field] { app.field = field; });
    bool focused = app.field == field;
    g.fill(area, state.hover && !focused ? color::Raised : color::Plum, 10);
    g.outline(area, focused ? color::Marigold : color::Raised, 10, focused ? 1.5f : 1);
    D2D1_RECT_F inner = D2D1::RectF(area.left + 14, area.top, area.right - 14, area.bottom);
    if (value.empty() && !focused) {
        g.text(placeholder, inner, Font::Body, color::Muted);
        return;
    }
    // Keep the end of a long line, and the caret, in view.
    std::wstring shown = value;
    while (!shown.empty() && g.textWidth(shown, Font::Body) > inner.right - inner.left - 4) shown.erase(0, 1);
    g.text(shown, inner, Font::Body, color::Ivory);
    if (focused) {
        float caret = inner.left + g.textWidth(shown, Font::Body) + 1;
        g.line(caret, area.top + 12, caret, area.bottom - 12, color::Marigold, 1.5f);
    }
}

std::wstring tvName(const Tv& tv) {
    if (!tv.name.empty()) return tv.name;
    return tv.address.empty() ? L"No TV yet" : L"Android TV";
}

std::wstring tvDetail(const Tv& tv) {
    return (tv.app ? L"Parda app at " : L"Full remote at ") + fromUtf8(tv.address.substr(0, tv.address.find(':')));
}

uint32_t statusColor(const App& app) {
    switch (app.link->state()) {
        case Link::State::Connected: return color::Good;
        case Link::State::Failed: return color::Bad;
        case Link::State::Connecting:
        case Link::State::Pairing: return color::Marigold;
        default: return color::Muted;
    }
}

// Shortens text with an ellipsis until it fits.
std::wstring fit(Canvas& g, std::wstring text, float width, Font font) {
    if (g.textWidth(text, font) <= width) return text;
    while (!text.empty() && g.textWidth(text + L"\x2026", font) > width) text.pop_back();
    return text + L"\x2026";
}

void topBar(App& app) {
    Canvas& g = app.canvas;
    g.image(app.logo, box(22, 16, 32, 32));
    g.image(app.wordmark, box(64, 15, 89, 34));

    const struct {
        Page page;
        wchar_t icon;
        const wchar_t* label;
    } tabs[] = {{Page::Remote, 0, L"Remote"},
                {Page::Cast, glyph::Tv, L"Cast"},
                {Page::Apps, glyph::Apps, L"Apps"},
                {Page::Settings, glyph::Settings, L"Settings"}};
    g.fill(box(290, 13, 436, 40), color::Plum, 20);
    float x = 294;
    for (const auto& tab : tabs) {
        D2D1_RECT_F area = box(x, 17, 107, 32);
        Page page = tab.page;
        State state = addRect(app, area, [&app, page] { showPage(app, page); });
        bool current = app.page == page;
        if (current) g.gradient(area, color::VelvetLight, color::Velvet, 16);
        else if (state.hover) g.fill(area, color::Raised, 16);
        uint32_t tint = current ? color::Ivory : color::Muted;
        if (tab.icon) g.icon(tab.icon, x + 24, 33, 14, tint);
        else remoteGlyph(g, x + 24, 33, tint);
        g.text(tab.label, box(x + 40, 17, 66, 32), Font::Label, tint);
        if (page == Page::Cast && app.cast->running()) g.circle(x + 96, 25, 3.5f, color::Marigold);
        bool news;
        {
            std::lock_guard<std::mutex> lock(app.mutex);
            news = !app.update.version.empty();
        }
        if (page == Page::Settings && news) g.circle(x + 100, 25, 3.5f, color::Marigold);
        x += 108;
    }

    // Which TV, and how it is doing.
    D2D1_RECT_F chip = box(744, 13, 204, 40);
    State state = addRect(app, chip, [&app] { app.tvMenu = true; });
    g.fill(chip, state.hover ? color::Raised : color::Plum, 20);
    g.circle(764, 33, 4.5f, statusColor(app));
    Tv tv = app.link->tv();
    g.text(fit(g, tvName(tv), 140, Font::Label), box(776, 15, 146, 20), Font::Label, color::Ivory);
    g.text(statusText(app), box(776, 33, 146, 17), Font::Small, color::Muted);
    g.icon(glyph::Down, 930, 33, 10, color::Muted);

    const struct {
        float x;
        wchar_t icon;
        bool close;
    } buttons[] = {{960, glyph::Minimize, false}, {998, glyph::Close, true}};
    for (const auto& b : buttons) {
        D2D1_RECT_F area = box(b.x, 17, 34, 32);
        bool close = b.close;
        State s = addRect(app, area, [&app, close] { close ? closeWindow(app) : minimizeWindow(app); });
        if (s.hover) g.fill(area, close ? 0xc42b1c : color::Raised, 8);
        g.icon(b.icon, b.x + 17, 33, 10, color::Ivory);
    }
}

// A round button on the remote's body, raised from it, with a caption.
void roundKey(App& app, float x, float y, float radius, wchar_t icon, const wchar_t* caption, uint16_t code) {
    Canvas& g = app.canvas;
    State state = addKey(app, x, y, radius, code);
    g.circle(x, y + 2.5f, radius, 0x000000, 0.35f);
    float sink = state.down ? 1.5f : 0;
    g.circle(x, y + sink, radius, state.down ? color::Velvet : state.hover ? 0x573945 : 0x4a313b);
    g.circle(x, y + sink + 1, radius - 1.2f, shade(state));
    if (icon) g.icon(icon, x, y + sink, 16, color::Ivory);
    if (caption) g.text(caption, box(x - 46, y + radius + 4, 92, 18), Font::Small, color::Muted, Align::Center);
}

// False once we know the TV only takes volume and playback keys.
}  // namespace

bool hasRemote(const App& app) {
    return app.link->state() != Link::State::Connected || (app.link->features() & proto::Remote);
}

namespace {

void remoteBody(App& app) {
    Canvas& g = app.canvas;
    D2D1_RECT_F body = box(24, 76, 296, 540);
    g.shadow(body, 46);
    g.gradient(body, 0x3a2630, 0x22161c, 46);
    g.outline(body, 0xffffff, 46, 1, 0.07f);
    size_t navigation = app.hits.size();

    const float cx = 172, cy = 204;
    g.circle(cx, cy + 3, 112, 0x000000, 0.3f);
    g.circle(cx, cy, 112, 0x1a1015);
    const struct {
        float from, dx, dy;
        wchar_t icon;
        uint16_t code;
    } arrows[] = {{225, 0, -1, glyph::Up, key::Up},
                  {315, 1, 0, glyph::Right, key::Right},
                  {45, 0, 1, glyph::Down, key::Down},
                  {135, -1, 0, glyph::Left, key::Left}};
    for (const auto& a : arrows) {
        Hit hit;
        hit.x = cx;
        hit.y = cy;
        hit.inner = 50;
        hit.outer = 110;
        hit.from = a.from;
        hit.sweep = 90;
        hit.key = a.code;
        State state = add(app, hit);
        g.slice(cx, cy, 53, 106, a.from + 1.2f, 87.6f, shade(state));
        g.icon(a.icon, cx + a.dx * 80, cy + a.dy * 80, 16, color::Ivory);
    }
    State ok = addKey(app, cx, cy, 45, key::Ok);
    g.circle(cx, cy, 48, 0x000000, 0.35f);
    g.circle(cx, cy, 45, ok.down ? GoldDown : ok.hover ? 0xffc86e : Gold);
    g.circle(cx, cy + 1.5f, 42, ok.down ? GoldDown : ok.hover ? Gold : color::Marigold);
    g.text(L"OK", box(cx - 45, cy - 45, 90, 90), Font::Heading, color::Ink, Align::Center);

    roundKey(app, 90, 354, 26, glyph::Back, L"Back", key::Back);
    roundKey(app, 172, 354, 26, glyph::Home, L"Home", key::Home);
    roundKey(app, 254, 354, 26, glyph::Menu, L"Menu", key::Menu);
    if (!hasRemote(app)) {
        app.hits.resize(navigation);
        D2D1_RECT_F dimmed = box(40, 88, 264, 312);
        g.fill(dimmed, 0x2e1e26, 36, 0.92f);
        g.text(L"Arrows, OK and Home need ADB debugging on the TV", box(64, 190, 216, 60), Font::Small,
               color::Muted, Align::Center, 1, true);
    }
    roundKey(app, 90, 440, 26, glyph::Rewind, L"Rewind", key::Rewind);
    roundKey(app, 172, 440, 26, 0, L"Play or pause", key::PlayPause);
    g.icon(glyph::Play, 166, 440, 12, color::Ivory);
    g.icon(glyph::Pause, 180, 440, 12, color::Ivory);
    roundKey(app, 254, 440, 26, glyph::Forward, L"Forward", key::Forward);

    // Volume rocker: two halves of one pill.
    D2D1_RECT_F rocker = box(56, 508, 160, 48);
    g.fill(box(56, 511, 160, 48), 0x000000, 24, 0.35f);
    g.fill(rocker, color::Raised, 24);
    Hit lower, higher;
    lower.area = box(56, 508, 62, 48);
    lower.key = key::VolumeDown;
    higher.area = box(154, 508, 62, 48);
    higher.key = key::VolumeUp;
    State down = add(app, lower), up = add(app, higher);
    if (down.hover || down.down) g.fill(lower.area, shade(down), 24);
    if (up.hover || up.down) g.fill(higher.area, shade(up), 24);
    g.icon(glyph::Minus, 86, 532, 14, color::Ivory);
    g.icon(glyph::Plus, 186, 532, 14, color::Ivory);
    g.icon(glyph::Volume, 136, 532, 16, color::Muted);
    g.text(L"Volume", box(90, 560, 92, 18), Font::Small, color::Muted, Align::Center);
    roundKey(app, 254, 532, 24, glyph::Mute, L"Mute", key::Mute);
}

// What the TV is showing, drawn as a TV on its stand.
void tvPicture(App& app) {
    Canvas& g = app.canvas;
    D2D1_RECT_F bezel = box(384, 112, 596, 344), screen = box(394, 122, 576, 324);
    g.glow(682, 300, 380, 250, color::Velvet, 0.22f);
    g.fill(box(662, 456, 40, 14), 0x0b0708);
    g.fill(box(604, 468, 156, 6), 0x0b0708, 3);
    g.fill(bezel, 0x0b0708, 10);
    g.gradient(screen, 0x2b1a22, 0x1d1217);

    bool connected = app.link->state() == Link::State::Connected;
    bool able = connected && (app.link->features() & proto::Preview);
    if (app.cast->running()) {
        g.icon(glyph::Tv, 682, 262, 34, color::Marigold);
        g.text(L"This laptop is on the TV", box(394, 296, 576, 30), Font::Heading, color::Ivory, Align::Center);
    } else if (able && app.settings.preview && app.picture) {
        g.image(app.picture, screen);
    } else {
        std::wstring why = !connected ? L"The TV's picture appears here once it is connected"
                           : !able ? L"This TV runs the Parda app, which cannot send its picture back"
                           : !app.settings.preview ? L"The TV's picture is turned off in Settings"
                                                   : L"Getting the TV's picture";
        g.icon(glyph::Tv, 682, 262, 34, color::Muted);
        g.text(why, box(394, 296, 576, 30), Font::Body, color::Muted, Align::Center);
    }
}

void remotePage(App& app) {
    Canvas& g = app.canvas;
    remoteBody(app);
    g.text(L"On the TV now", box(384, 74, 300, 30), Font::Heading, color::Ivory);
    if (app.link->state() == Link::State::Connected && !app.link->tv().app) {
        plainButton(app, box(852, 74, 128, 30), L"Screenshot", [&app] { savePicture(app); }, glyph::Camera);
    }
    tvPicture(app);
    if (hasRemote(app)) {
        textField(app, box(384, 492, 596, 44), app.typed, L"Just start typing and it goes to the TV", Field::TvText);
    } else {
        g.text(L"Typing also needs ADB debugging.", box(384, 492, 596, 44), Font::Small, color::Muted);
    }

    const wchar_t* shortcuts[][2] = {{L"Arrows", L"Move"},           {L"Enter", L"OK"},
                                     {L"Esc", L"Back"},             {L"Home", L"Home"},
                                     {L"Ctrl+Space", L"Play"},      {L"Ctrl+\u2191 \u2193", L"Volume"},
                                     {L"Ctrl+M", L"Mute"},          {L"Ctrl+F", L"Search"}};
    float x = 384, y = 556;
    for (const auto& s : shortcuts) {
        float cap = g.textWidth(s[0], Font::Small) + 16, label = g.textWidth(s[1], Font::Small);
        if (x + cap + 8 + label > 980) {
            x = 384;
            y += 30;
        }
        g.outline(box(x, y, cap, 23), color::Hover, 6);
        g.text(s[0], box(x, y, cap, 23), Font::Small, color::Ivory, Align::Center);
        g.text(s[1], box(x + cap + 7, y, label + 4, 23), Font::Small, color::Muted);
        x += cap + label + 26;
    }
}

// The curtain is the screen's cover: closed until the laptop is on the TV.
void curtain(App& app, const D2D1_RECT_F& screen) {
    Canvas& g = app.canvas;
    float open = app.curtain;
    float half = (screen.right - screen.left) / 2;
    float width = half + (44 - half) * open;
    g.pleats(D2D1::RectF(screen.left, screen.top, screen.left + width, screen.bottom), 9);
    g.pleats(D2D1::RectF(screen.right - width, screen.top, screen.right, screen.bottom), 9);
    if (open < 0.02f) {
        float middle = (screen.left + screen.right) / 2;
        g.line(middle, screen.top, middle, screen.bottom, 0x2a0810, 3);
    }
    // Scalloped valance across the top.
    g.fill(D2D1::RectF(screen.left, screen.top, screen.right, screen.top + 18), color::VelvetDark);
    for (float x = screen.left + 22; x < screen.right + 22; x += 43) g.circle(x, screen.top + 14, 23, color::VelvetDark);
    g.fill(D2D1::RectF(screen.left, screen.top, screen.right, screen.top + 8), 0x3f0d19);
}

void delayGraph(App& app, const D2D1_RECT_F& area) {
    Canvas& g = app.canvas;
    g.line(area.left, area.bottom, area.right, area.bottom, color::Hover);
    if (app.delays.size() < 2) return;
    float top = std::max(100.0f, *std::max_element(app.delays.begin(), app.delays.end()) * 1.15f);
    float step = (area.right - area.left) / 59;
    for (size_t i = 1; i < app.delays.size(); i++) {
        auto y = [&](float ms) { return area.bottom - (area.bottom - area.top) * ms / top; };
        g.line(area.left + (i - 1) * step, y(app.delays[i - 1]), area.left + i * step, y(app.delays[i]),
               color::Marigold, 2);
    }
}

void castPage(App& app) {
    Canvas& g = app.canvas;
    bool casting = app.cast->running();
    D2D1_RECT_F frame = box(132, 74, 776, 450), screen = shrink(frame, 12);
    g.shadow(frame, 16);
    g.fill(frame, 0x0b0708, 16);
    g.clip(screen);
    g.fill(screen, 0x25151c);
    g.glow(520, 100, 420, 300, color::Velvet, 0.35f);

    if (casting && app.link->state() == Link::State::Connected) {
        CastStats stats = app.cast->stats();
        g.text(L"This laptop is on the TV", box(236, 122, 400, 24), Font::Heading, color::Marigold);
        std::wstring delay = stats.latencyMs ? std::to_wstring(stats.latencyMs) : L"--";
        g.text(delay, box(232, 156, 240, 96), Font::Huge, color::Ivory);
        float after = 234 + g.textWidth(delay, Font::Huge) + 8;
        g.text(L"ms delay", box(after, 200, 90, 40), Font::Body, color::Muted);

        wchar_t speed[16];
        swprintf(speed, 16, L"%.1f", stats.kbps / 1000.0);
        g.text(std::to_wstring(stats.fps), box(590, 170, 100, 34), Font::Figure, color::Ivory);
        g.text(L"frames a second", box(590, 204, 110, 20), Font::Small, color::Muted);
        g.text(speed, box(722, 170, 90, 34), Font::Figure, color::Ivory);
        g.text(L"Mbit/s", box(722, 204, 90, 20), Font::Small, color::Muted);

        delayGraph(app, box(236, 292, 568, 140));
        g.text(stats.fps == 0 && stats.latencyMs == 0 ? L"The picture is still, so nothing needs sending"
                                                      : L"Delay over the last two minutes",
               box(236, 442, 568, 22), Font::Small, color::Muted);
    } else if (casting) {
        g.text(L"Waiting for the TV", screen, Font::Heading, color::Ivory, Align::Center);
    }
    curtain(app, screen);
    g.unclip();

    // Footlights under the stage come on while casting.
    for (float x = 168; x <= 872; x += 44) {
        if (casting) g.glow(x, 540, 16, 12, color::Marigold, 0.45f);
        g.circle(x, 540, 2.5f, casting ? color::Marigold : color::Hover);
    }

    D2D1_RECT_F action = box(132, 562, 216, 52);
    if (casting) {
        State state = addRect(app, action, [&app] { toggleCast(app); });
        g.fill(action, state.hover ? color::Velvet : color::VelvetDark, 12);
        g.outline(action, color::VelvetLight, 12, 1.5f);
        g.icon(glyph::Stop, 188, 588, 13, color::Ivory);
        g.text(L"Stop casting", box(206, 562, 140, 52), Font::Label, color::Ivory);
    } else {
        primaryButton(app, action, L"Start casting", glyph::Tv, [&app] { toggleCast(app); });
    }

    segmented(app, 372, 571, 236, {L"Smooth, 60 fps", L"Light, 30 fps"}, app.settings.fps == 60 ? 0 : 1,
              [&app](int index) { setFps(app, index == 0 ? 60 : 30); });
    int screens = std::min(GetSystemMetrics(SM_CMONITORS), 3);
    if (screens > 1) {
        std::vector<std::wstring> names = {L"Main"};
        for (int i = 1; i < screens; i++) names.push_back(L"Screen " + std::to_wstring(i + 1));
        segmented(app, 620, 571, screens * 66.0f, names, std::min(app.settings.monitor, screens - 1),
                  [&app](int index) { setMonitor(app, index); });
    }
    toggle(app, box(screens > 1 ? 826 : 700, 571, screens > 1 ? 82 : 208, 34), screens > 1 ? L"Sound" : L"Laptop sound",
           app.settings.sound, [&app] { toggleSound(app); });
}

Canvas::Image iconFor(App& app, const std::string& component) {
    auto known = app.icons.find(component);
    if (known != app.icons.end()) return known->second;
    Canvas::Image image = app.canvas.loadFile(Link::iconPath(component));
    if (image) app.icons[component] = image;
    return image;
}

void appsPage(App& app) {
    Canvas& g = app.canvas;
    Tv tv = app.link->tv();
    if (tv.app) {
        g.text(L"This TV runs the Parda app, which is for casting.", box(24, 260, 992, 30), Font::Heading,
               color::Ivory, Align::Center);
        g.text(L"Turn on ADB debugging on the TV to get the remote, its apps and links.", box(24, 292, 992, 30),
               Font::Body, color::Muted, Align::Center);
        return;
    }
    textField(app, box(24, 76, 580, 40), app.url, L"Paste a web link to open it on the TV", Field::Url);
    plainButton(app, box(614, 76, 116, 40), L"Open on TV", [&app] { openUrl(app); });
    plainButton(app, box(876, 76, 140, 40), L"Install APK", [&app] { pickApk(app); }, glyph::Package);

    std::vector<TvApp> shown;
    for (const TvApp& item : app.apps) {
        // The launcher is what the Home button already does.
        if (item.component.find("projengmenu") == std::string::npos) shown.push_back(item);
    }
    int rows = static_cast<int>(shown.size() + 4) / 5;
    app.appRow = std::max(0, std::min(app.appRow, rows - 3));
    for (size_t i = app.appRow * 5; i < shown.size() && i < (app.appRow + 3) * 5u; i++) {
        const TvApp item = shown[i];
        float x = 24 + (i % 5) * 201.0f, y = 138 + (i / 5 - app.appRow) * 148.0f;
        D2D1_RECT_F tile = box(x, y, 188, 106);
        State state = addRect(app, box(x, y, 188, 134), [&app, item] { launchApp(app, item); });
        if (state.hover) {
            g.shadow(tile, 12);
            tile = box(x - 3, y - 3, 194, 110);
        }
        std::wstring label = fromUtf8(item.label);
        g.fill(tile, color::Raised, 12);
        if (Canvas::Image image = iconFor(app, item.component)) {
            D2D1_SIZE_F size = image->GetSize();
            if (size.width > size.height * 1.3f) g.image(image, tile, 12);
            else g.image(image, box(x + 62, y + 21, 64, 64));
        } else {
            g.text(label.substr(0, 1), tile, Font::Figure, color::Muted, Align::Center);
        }
        if (state.hover) g.outline(tile, color::Marigold, 12, 2);
        g.text(fit(g, label, 188, Font::Small), box(x, y + 112, 188, 22), Font::Small,
               state.hover ? color::Ivory : color::Muted, Align::Center);
    }
    if (shown.empty()) {
        g.text(L"Your TV's apps show up here once it is connected.", box(24, 300, 992, 40), Font::Body, color::Muted,
               Align::Center);
    }
    g.text(rows > 3 ? L"Scroll for more. Drop an APK file on this window to install it."
                    : L"Drop an APK file on this window to install it on the TV.",
           box(24, 592, 992, 22), Font::Small, color::Muted, Align::Center);
}

void savedTvs(App& app) {
    Canvas& g = app.canvas;
    g.text(L"Your TVs", box(24, 76, 300, 26), Font::Heading, color::Ivory);
    if (app.settings.tvs.empty()) {
        g.text(L"No TV yet. Press Find TVs.", box(24, 108, 480, 40), Font::Body, color::Muted);
        return;
    }
    // Four fit, so keep the selected one among them.
    int count = static_cast<int>(app.settings.tvs.size());
    int first = std::max(0, std::min(app.settings.current - 3, count - 4));
    for (int i = first; i < count && i < first + 4; i++) {
        const Tv tv = app.settings.tvs[i];
        float y = 108 + (i - first) * 62.0f;
        D2D1_RECT_F card = box(24, y, 484, 54);
        bool current = i == app.settings.current;
        g.fill(card, color::Plum, 12);
        if (current) g.outline(card, color::Velvet, 12, 1.5f);
        g.icon(glyph::Tv, 50, y + 27, 18, current ? color::Marigold : color::Muted);
        g.text(fit(g, tvName(tv), 220, Font::Label), box(72, y + 7, 224, 22), Font::Label, color::Ivory);
        g.text(tvDetail(tv), box(72, y + 29, 224, 18), Font::Small, color::Muted);
        if (!current) {
            plainButton(app, box(394, y + 12, 64, 30), L"Use", [&app, tv] { useTv(app, tv); });
        } else if (!tv.app && app.link->state() == Link::State::Connected) {
            plainButton(app, box(302, y + 12, 156, 30), L"Put Parda on TV", [&app] { installTvApp(app); });
        } else {
            g.icon(glyph::Check, 408, y + 27, 12, color::Good);
            g.text(L"In use", box(420, y + 12, 50, 30), Font::Small, color::Muted);
        }
        D2D1_RECT_F remove = box(468, y + 12, 30, 30);
        State state = addRect(app, remove, [&app, i] { forgetTv(app, i); });
        if (state.hover) g.fill(remove, color::Hover, 8);
        g.icon(glyph::Remove, 483, y + 27, 10, color::Muted);
    }
}

void settingsPage(App& app) {
    Canvas& g = app.canvas;
    savedTvs(app);

    primaryButton(app, box(24, 366, 140, 40), app.finder.busy() ? L"Looking" : L"Find TVs", glyph::Search,
                  [&app] { findTv(app); });
    textField(app, box(176, 366, 250, 40), app.address, L"Or type an IP address", Field::Address);
    plainButton(app, box(436, 366, 72, 40), L"Add", [&app] { addAddress(app); });

    // Found TVs that are not saved yet.
    float y = 418;
    int listed = 0;
    for (const Tv& tv : app.finder.found()) {
        bool known = std::any_of(app.settings.tvs.begin(), app.settings.tvs.end(), [&](const Tv& t) {
            // A TV saved with debugging does not also need its Parda app entry.
            return (!tv.id.empty() && t.id == tv.id) || (t.app == tv.app && t.address == tv.address) ||
                   (tv.app && !t.app && hostOf(t.address) == hostOf(tv.address));
        });
        if (known || listed == 4) continue;
        listed++;
        g.text(fit(g, tvName(tv), 170, Font::Body), box(24, y, 174, 30), Font::Body, color::Ivory);
        g.text(tvDetail(tv), box(204, y, 230, 30), Font::Small, color::Muted);
        plainButton(app, box(436, y + 1, 72, 28), L"Add", [&app, tv] { useTv(app, tv); });
        y += 34;
    }
    if (app.finder.busy()) {
        g.text(L"Looking on your network...", box(24, y, 400, 30), Font::Body, color::Muted);
    } else if (!listed) {
        g.text(L"A TV shows up when it is on this Wi-Fi with the Parda app open, or has ADB debugging on.",
               box(24, 420, 470, 44), Font::Small, color::Muted, Align::Left, 1, true);
    }

    plainButton(app, box(24, 564, 200, 40), L"How to set up a TV", [] { openSetupGuide(); });

    g.line(532, 80, 532, 612, color::Raised);
    g.text(L"Preferences", box(556, 76, 300, 26), Font::Heading, color::Ivory);
    toggle(app, box(556, 110, 460, 34), L"Keep running in the tray when closed", app.settings.closeToTray,
           [&app] { toggleTray(app); });
    toggle(app, box(556, 152, 460, 34),
           app.hotkeyTaken ? L"Ctrl+Alt+T is used by another program" : L"Ctrl+Alt+T starts and stops casting",
           app.settings.hotkey, [&app] { toggleHotkey(app); });
    toggle(app, box(556, 194, 460, 34), L"Show the TV's picture on the Remote page", app.settings.preview,
           [&app] { togglePreview(app); });
    toggle(app, box(556, 236, 460, 34), L"Check for updates", app.settings.checkUpdates,
           [&app] { toggleUpdates(app); });
    g.text(L"Let go of the TV after", box(556, 278, 220, 34), Font::Body, color::Ivory);
    int minutes = app.settings.idleMinutes;
    segmented(app, 796, 278, 220, {L"1 min", L"5 min", L"15 min"}, minutes == 1 ? 0 : minutes == 15 ? 2 : 1,
              [&app](int index) { setIdleMinutes(app, index == 0 ? 1 : index == 2 ? 15 : 5); });

    D2D1_RECT_F about = box(556, 452, 460, 160);
    g.fill(about, color::Plum, 16);
    g.image(app.logo, box(576, 472, 56, 56));
    g.text(std::wstring(AppName) + L" " + AppVersion, box(648, 474, 240, 26), Font::Heading, color::Ivory);
    g.text(L"Remote and screen casting for your TV", box(648, 502, 340, 22), Font::Small, color::Muted);
    std::wstring version;
    {
        std::lock_guard<std::mutex> lock(app.mutex);
        version = app.update.version;
    }
    if (!version.empty()) {
        primaryButton(app, box(576, 552, 180, 40), app.busy ? L"Updating" : L"Update to " + version, 0,
                      [&app] { applyUpdate(app); });
    } else {
        plainButton(app, box(576, 552, 180, 40), app.checking ? L"Checking" : L"Check for updates",
                    [&app] { checkForUpdates(app, true); });
    }
    plainButton(app, box(768, 552, 110, 40), L"Website", [] { openWebsite(); });
    plainButton(app, box(890, 552, 106, 40), L"Open log", [] { openLog(); });
}

void noTvYet(App& app) {
    Canvas& g = app.canvas;
    g.glow(520, 280, 360, 220, color::Velvet, 0.3f);
    g.image(app.logo, box(476, 170, 88, 88));
    g.text(L"Let's find your TV", box(220, 282, 600, 36), Font::Title, color::Ivory, Align::Center);
    g.text(L"Keep it on the same Wi-Fi as this laptop.", box(220, 322, 600, 26), Font::Body, color::Muted,
           Align::Center);
    primaryButton(app, box(440, 368, 160, 46), L"Find TVs", glyph::Search, [&app] {
        showPage(app, Page::Settings);
        findTv(app);
    });
}

// Choosing between saved TVs, dropped down from the chip in the top bar.
void tvMenu(App& app) {
    Canvas& g = app.canvas;
    // Anywhere else closes it.
    addRect(app, box(0, 0, WindowWidth, WindowHeight), [&app] { app.tvMenu = false; });
    int count = static_cast<int>(app.settings.tvs.size());
    D2D1_RECT_F panel = box(734, 58, 224, count * 46.0f + 50);
    g.shadow(panel, 14);
    g.fill(panel, color::Plum, 14);
    g.outline(panel, color::Hover, 14);
    addRect(app, panel, [] {});
    float y = 64;
    for (int i = 0; i < count; i++) {
        const Tv tv = app.settings.tvs[i];
        D2D1_RECT_F row = box(740, y, 212, 42);
        State state = addRect(app, row, [&app, tv] {
            app.tvMenu = false;
            useTv(app, tv);
        });
        if (state.hover) g.fill(row, color::Raised, 10);
        g.text(fit(g, tvName(tv), 162, Font::Label), box(752, y + 2, 166, 22), Font::Label, color::Ivory);
        g.text(tvDetail(tv), box(752, y + 22, 180, 18), Font::Small, color::Muted);
        if (i == app.settings.current) g.icon(glyph::Check, 934, y + 21, 12, color::Marigold);
        y += 46;
    }
    D2D1_RECT_F row = box(740, y, 212, 36);
    State state = addRect(app, row, [&app] {
        app.tvMenu = false;
        showPage(app, Page::Settings);
    });
    if (state.hover) g.fill(row, color::Raised, 10);
    g.text(L"Add or manage TVs", box(752, y, 190, 36), Font::Body, color::Marigold);
}

// A Parda TV app asks for the code on its screen the first time.
void pairing(App& app) {
    Canvas& g = app.canvas;
    addRect(app, box(0, HeaderHeight, WindowWidth, WindowHeight - HeaderHeight), [] {});
    g.fill(box(0, HeaderHeight, WindowWidth, WindowHeight - HeaderHeight), 0x000000, 0, 0.7f);
    D2D1_RECT_F panel = box(310, 170, 420, 290);
    g.shadow(panel, 20);
    g.fill(panel, color::Plum, 20);
    bool wrong = app.link->codeRejected();
    g.text(L"Type the code on the TV", box(310, 192, 420, 30), Font::Heading, color::Ivory, Align::Center);
    g.text(wrong ? L"That code did not match. Try again." : tvName(app.link->tv()) + L" is showing 4 digits",
           box(310, 222, 420, 22), Font::Small, wrong ? color::Bad : color::Muted, Align::Center);
    for (int i = 0; i < 4; i++) {
        D2D1_RECT_F cell = box(368 + i * 78.0f, 266, 66, 80);
        g.fill(cell, color::Ink, 12);
        bool next = i == static_cast<int>(app.code.size());
        g.outline(cell, next ? color::Marigold : color::Hover, 12, next ? 1.5f : 1);
        if (i < static_cast<int>(app.code.size())) {
            g.text(app.code.substr(i, 1), cell, Font::Code, color::Ivory, Align::Center);
        }
    }
    plainButton(app, box(460, 388, 120, 40), L"Cancel", [&app] { cancelPairing(app); });
}

}  // namespace

std::wstring statusText(const App& app) {
    switch (app.link->state()) {
        case Link::State::Connected:
            return L"Connected";
        case Link::State::Connecting:
            return L"Connecting";
        case Link::State::Pairing:
            return L"Waiting for the code";
        case Link::State::Failed: {
            std::string error = app.link->error();
            if (error.find("Allow") != std::string::npos) return L"Press Allow on the TV";
            if (error.find("code") != std::string::npos) return L"Not paired";
            return L"Not reachable";
        }
        default:
            return app.settings.tvs.empty() ? L"Find one in Settings" : L"Resting";
    }
}

void paintWindow(App& app) {
    app.hits.clear();
    app.canvas.begin(color::Ink);
    // Stage light from above.
    app.canvas.glow(520, 0, 620, 300, color::VelvetDark, 0.45f);
    topBar(app);
    if (app.settings.tvs.empty() && app.page != Page::Settings) {
        noTvYet(app);
    } else {
        switch (app.page) {
            case Page::Remote: remotePage(app); break;
            case Page::Cast: castPage(app); break;
            case Page::Apps: appsPage(app); break;
            case Page::Settings: settingsPage(app); break;
        }
    }
    if (app.link->state() == Link::State::Pairing) pairing(app);
    if (app.tvMenu) tvMenu(app);
    if (!app.toast.empty()) {
        float width = app.canvas.textWidth(app.toast, Font::Label) + 44;
        D2D1_RECT_F pill = box(520 - width / 2, 586, width, 40);
        app.canvas.shadow(pill, 20);
        app.canvas.fill(pill, color::Ivory, 20);
        app.canvas.text(app.toast, pill, Font::Label, color::Ink, Align::Center);
    }
    if (!app.canvas.end()) {
        app.icons.clear();
        app.logo.Reset();
        app.picture.Reset();
        app.pictureCount = 0;
    }
}
