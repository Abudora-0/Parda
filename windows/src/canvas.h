#pragma once

#include "common.h"

#include <d2d1.h>
#include <dwrite.h>
#include <wincodec.h>
#include <wrl/client.h>

#include <vector>

namespace color {
constexpr uint32_t Ink = 0x1c1216;       // window
constexpr uint32_t Plum = 0x281a20;      // panels and fields
constexpr uint32_t Raised = 0x36222b;    // buttons
constexpr uint32_t Hover = 0x452c37;
constexpr uint32_t Velvet = 0x8e2339;    // curtain and selection
constexpr uint32_t VelvetDark = 0x5e1526;
constexpr uint32_t VelvetLight = 0xb0354f;
constexpr uint32_t Ivory = 0xf6ecdd;     // text
constexpr uint32_t Muted = 0xab949a;
constexpr uint32_t Marigold = 0xf2a93b;  // the main action and "lit" things
constexpr uint32_t Good = 0x7cc68d;
constexpr uint32_t Bad = 0xec7a6d;
}  // namespace color

enum class Font { Wordmark, Title, Heading, Body, Small, Label, Figure, Code, Huge, Count };
enum class Align { Left, Center, Right };

inline D2D1_RECT_F box(float x, float y, float width, float height) {
    return D2D1::RectF(x, y, x + width, y + height);
}

// Thin Direct2D wrapper. All coordinates are DPI-independent units.
class Canvas {
public:
    using Image = Microsoft::WRL::ComPtr<ID2D1Bitmap>;

    bool attach(HWND window);
    void resize();
    void begin(uint32_t background);
    // False if the device was lost; images must then be loaded again.
    bool end();

    void fill(const D2D1_RECT_F& area, uint32_t rgb, float radius = 0, float alpha = 1);
    // Top to bottom.
    void gradient(const D2D1_RECT_F& area, uint32_t top, uint32_t bottom, float radius = 0);
    // A soft round light, strongest in the middle.
    void glow(float x, float y, float radiusX, float radiusY, uint32_t rgb, float alpha);
    void shadow(const D2D1_RECT_F& area, float radius);
    void outline(const D2D1_RECT_F& area, uint32_t rgb, float radius, float width = 1, float alpha = 1);
    void circle(float x, float y, float radius, uint32_t rgb, float alpha = 1);
    void line(float x1, float y1, float x2, float y2, uint32_t rgb, float width = 1, float alpha = 1);
    // A slice of a ring. Angles in degrees, clockwise from the right.
    void slice(float x, float y, float inner, float outer, float from, float sweep, uint32_t rgb);
    // Vertical curtain folds filling the area.
    void pleats(const D2D1_RECT_F& area, int count);
    void text(const std::wstring& text, const D2D1_RECT_F& area, Font font, uint32_t rgb,
              Align align = Align::Left, float alpha = 1, bool wrap = false);
    float textWidth(const std::wstring& text, Font font);
    void icon(wchar_t glyph, float x, float y, float size, uint32_t rgb, float alpha = 1);
    void image(const Image& image, const D2D1_RECT_F& area, float radius = 0);
    void clip(const D2D1_RECT_F& area);
    void unclip();

    Image loadFile(const std::wstring& path);
    Image loadIcon(HICON icon);
    Image loadMemory(const std::vector<uint8_t>& data);

private:
    bool createTarget();
    ID2D1SolidColorBrush* brush(uint32_t rgb, float alpha);
    Image fromSource(IWICBitmapSource* source);

    HWND window_ = nullptr;
    Microsoft::WRL::ComPtr<ID2D1Factory> factory_;
    Microsoft::WRL::ComPtr<IDWriteFactory> write_;
    Microsoft::WRL::ComPtr<IWICImagingFactory> wic_;
    Microsoft::WRL::ComPtr<ID2D1HwndRenderTarget> target_;
    Microsoft::WRL::ComPtr<ID2D1SolidColorBrush> brush_;
    Microsoft::WRL::ComPtr<IDWriteTextFormat> formats_[static_cast<int>(Font::Count)];
    std::vector<std::pair<int, Microsoft::WRL::ComPtr<IDWriteTextFormat>>> iconFormats_;
};
