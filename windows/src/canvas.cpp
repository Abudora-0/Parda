#include "canvas.h"

#include <cmath>

using Microsoft::WRL::ComPtr;

namespace {

struct FontSpec {
    const wchar_t* family;
    const wchar_t* fallback;
    float size;
    DWRITE_FONT_WEIGHT weight;
};

const FontSpec Fonts[] = {
    {L"Bahnschrift", L"Segoe UI", 22, DWRITE_FONT_WEIGHT_SEMI_BOLD},                 // Wordmark
    {L"Bahnschrift", L"Segoe UI", 26, DWRITE_FONT_WEIGHT_SEMI_BOLD},                 // Title
    {L"Segoe UI Variable Display", L"Segoe UI", 15, DWRITE_FONT_WEIGHT_SEMI_BOLD},   // Heading
    {L"Segoe UI Variable Text", L"Segoe UI", 14, DWRITE_FONT_WEIGHT_NORMAL},         // Body
    {L"Segoe UI Variable Text", L"Segoe UI", 12, DWRITE_FONT_WEIGHT_NORMAL},         // Small
    {L"Segoe UI Variable Text", L"Segoe UI", 14, DWRITE_FONT_WEIGHT_SEMI_BOLD},      // Label
    {L"Bahnschrift", L"Segoe UI", 24, DWRITE_FONT_WEIGHT_NORMAL},                    // Figure
    {L"Bahnschrift", L"Segoe UI", 44, DWRITE_FONT_WEIGHT_SEMI_BOLD},                 // Code
    {L"Bahnschrift", L"Segoe UI", 80, DWRITE_FONT_WEIGHT_LIGHT},                     // Huge
};

D2D1_COLOR_F toColor(uint32_t rgb, float alpha) {
    return D2D1::ColorF(rgb, alpha);
}

}  // namespace

bool Canvas::attach(HWND window) {
    window_ = window;
    if (FAILED(D2D1CreateFactory(D2D1_FACTORY_TYPE_SINGLE_THREADED, factory_.GetAddressOf())) ||
        FAILED(DWriteCreateFactory(DWRITE_FACTORY_TYPE_SHARED, __uuidof(IDWriteFactory),
                                   reinterpret_cast<IUnknown**>(write_.GetAddressOf())))) {
        return false;
    }
    CoCreateInstance(CLSID_WICImagingFactory, nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&wic_));

    ComPtr<IDWriteFontCollection> installed;
    write_->GetSystemFontCollection(&installed);
    for (int i = 0; i < static_cast<int>(Font::Count); i++) {
        const FontSpec& spec = Fonts[i];
        UINT32 index = 0;
        BOOL found = FALSE;
        if (installed) installed->FindFamilyName(spec.family, &index, &found);
        write_->CreateTextFormat(found ? spec.family : spec.fallback, nullptr, spec.weight,
                                 DWRITE_FONT_STYLE_NORMAL, DWRITE_FONT_STRETCH_NORMAL, spec.size, L"en-us",
                                 &formats_[i]);
    }
    return createTarget();
}

bool Canvas::createTarget() {
    RECT client;
    GetClientRect(window_, &client);
    float dpi = static_cast<float>(GetDpiForWindow(window_));
    // Software rendering: a window this simple does not justify loading a second GPU context.
    D2D1_RENDER_TARGET_PROPERTIES properties = D2D1::RenderTargetProperties(
        D2D1_RENDER_TARGET_TYPE_SOFTWARE, D2D1::PixelFormat(), dpi, dpi);
    if (FAILED(factory_->CreateHwndRenderTarget(
            properties,
            D2D1::HwndRenderTargetProperties(window_, D2D1::SizeU(client.right, client.bottom)), &target_))) {
        return false;
    }
    target_->SetTextAntialiasMode(D2D1_TEXT_ANTIALIAS_MODE_GRAYSCALE);
    return SUCCEEDED(target_->CreateSolidColorBrush(toColor(0, 1), &brush_));
}

void Canvas::resize() {
    if (!target_) return;
    RECT client;
    GetClientRect(window_, &client);
    float dpi = static_cast<float>(GetDpiForWindow(window_));
    target_->SetDpi(dpi, dpi);
    target_->Resize(D2D1::SizeU(client.right, client.bottom));
}

void Canvas::begin(uint32_t background) {
    if (!target_) createTarget();
    target_->BeginDraw();
    target_->Clear(toColor(background, 1));
}

bool Canvas::end() {
    if (target_->EndDraw() != D2DERR_RECREATE_TARGET) return true;
    brush_.Reset();
    target_.Reset();
    InvalidateRect(window_, nullptr, FALSE);
    return false;
}

ID2D1SolidColorBrush* Canvas::brush(uint32_t rgb, float alpha) {
    brush_->SetColor(toColor(rgb, alpha));
    return brush_.Get();
}

void Canvas::fill(const D2D1_RECT_F& area, uint32_t rgb, float radius, float alpha) {
    if (radius > 0) {
        target_->FillRoundedRectangle(D2D1::RoundedRect(area, radius, radius), brush(rgb, alpha));
    } else {
        target_->FillRectangle(area, brush(rgb, alpha));
    }
}

void Canvas::gradient(const D2D1_RECT_F& area, uint32_t top, uint32_t bottom, float radius) {
    D2D1_GRADIENT_STOP stops[] = {{0, toColor(top, 1)}, {1, toColor(bottom, 1)}};
    ComPtr<ID2D1GradientStopCollection> collection;
    ComPtr<ID2D1LinearGradientBrush> paint;
    if (FAILED(target_->CreateGradientStopCollection(stops, 2, &collection)) ||
        FAILED(target_->CreateLinearGradientBrush(
            D2D1::LinearGradientBrushProperties(D2D1::Point2F(0, area.top), D2D1::Point2F(0, area.bottom)),
            collection.Get(), &paint))) {
        return;
    }
    target_->FillRoundedRectangle(D2D1::RoundedRect(area, radius, radius), paint.Get());
}

void Canvas::glow(float x, float y, float radiusX, float radiusY, uint32_t rgb, float alpha) {
    D2D1_GRADIENT_STOP stops[] = {{0, toColor(rgb, alpha)}, {1, toColor(rgb, 0)}};
    ComPtr<ID2D1GradientStopCollection> collection;
    ComPtr<ID2D1RadialGradientBrush> paint;
    if (FAILED(target_->CreateGradientStopCollection(stops, 2, &collection)) ||
        FAILED(target_->CreateRadialGradientBrush(
            D2D1::RadialGradientBrushProperties(D2D1::Point2F(x, y), D2D1::Point2F(), radiusX, radiusY),
            collection.Get(), &paint))) {
        return;
    }
    target_->FillEllipse(D2D1::Ellipse(D2D1::Point2F(x, y), radiusX, radiusY), paint.Get());
}

void Canvas::shadow(const D2D1_RECT_F& area, float radius) {
    for (int i = 5; i >= 1; i--) {
        float spread = i * 2.5f;
        fill(D2D1::RectF(area.left - spread, area.top - spread + 6, area.right + spread, area.bottom + spread + 6),
             0x000000, radius + spread, 0.07f);
    }
}

void Canvas::outline(const D2D1_RECT_F& area, uint32_t rgb, float radius, float width, float alpha) {
    D2D1_RECT_F inner = D2D1::RectF(area.left + width / 2, area.top + width / 2, area.right - width / 2,
                                    area.bottom - width / 2);
    target_->DrawRoundedRectangle(D2D1::RoundedRect(inner, radius, radius), brush(rgb, alpha), width);
}

void Canvas::circle(float x, float y, float radius, uint32_t rgb, float alpha) {
    target_->FillEllipse(D2D1::Ellipse(D2D1::Point2F(x, y), radius, radius), brush(rgb, alpha));
}

void Canvas::line(float x1, float y1, float x2, float y2, uint32_t rgb, float width, float alpha) {
    target_->DrawLine(D2D1::Point2F(x1, y1), D2D1::Point2F(x2, y2), brush(rgb, alpha), width);
}

void Canvas::slice(float x, float y, float inner, float outer, float from, float sweep, uint32_t rgb) {
    const float toRadians = 3.14159265f / 180;
    auto point = [&](float radius, float angle) {
        return D2D1::Point2F(x + radius * std::cos(angle * toRadians), y + radius * std::sin(angle * toRadians));
    };
    ComPtr<ID2D1PathGeometry> path;
    ComPtr<ID2D1GeometrySink> sink;
    if (FAILED(factory_->CreatePathGeometry(&path)) || FAILED(path->Open(&sink))) return;
    D2D1_ARC_SIZE size = sweep > 180 ? D2D1_ARC_SIZE_LARGE : D2D1_ARC_SIZE_SMALL;
    sink->BeginFigure(point(outer, from), D2D1_FIGURE_BEGIN_FILLED);
    sink->AddArc(D2D1::ArcSegment(point(outer, from + sweep), D2D1::SizeF(outer, outer), 0,
                                  D2D1_SWEEP_DIRECTION_CLOCKWISE, size));
    sink->AddLine(point(inner, from + sweep));
    sink->AddArc(D2D1::ArcSegment(point(inner, from), D2D1::SizeF(inner, inner), 0,
                                  D2D1_SWEEP_DIRECTION_COUNTER_CLOCKWISE, size));
    sink->EndFigure(D2D1_FIGURE_END_CLOSED);
    sink->Close();
    target_->FillGeometry(path.Get(), brush(rgb, 1));
}

void Canvas::pleats(const D2D1_RECT_F& area, int count) {
    D2D1_GRADIENT_STOP stops[] = {{0.0f, toColor(color::VelvetDark, 1)},
                                  {0.55f, toColor(color::VelvetLight, 1)},
                                  {1.0f, toColor(color::VelvetDark, 1)}};
    ComPtr<ID2D1GradientStopCollection> collection;
    if (FAILED(target_->CreateGradientStopCollection(stops, 3, &collection))) return;
    float width = (area.right - area.left) / count;
    ComPtr<ID2D1LinearGradientBrush> gradient;
    if (FAILED(target_->CreateLinearGradientBrush(
            D2D1::LinearGradientBrushProperties(D2D1::Point2F(0, 0), D2D1::Point2F(width, 0)),
            collection.Get(), &gradient))) {
        return;
    }
    for (int i = 0; i < count; i++) {
        float left = area.left + i * width;
        gradient->SetStartPoint(D2D1::Point2F(left, 0));
        gradient->SetEndPoint(D2D1::Point2F(left + width, 0));
        // Overlap by a hair so no seam shows between folds.
        target_->FillRectangle(D2D1::RectF(left, area.top, left + width + 0.5f, area.bottom), gradient.Get());
    }
}

void Canvas::text(const std::wstring& text, const D2D1_RECT_F& area, Font font, uint32_t rgb, Align align,
                  float alpha, bool wrap) {
    IDWriteTextFormat* format = formats_[static_cast<int>(font)].Get();
    format->SetTextAlignment(align == Align::Left     ? DWRITE_TEXT_ALIGNMENT_LEADING
                             : align == Align::Center ? DWRITE_TEXT_ALIGNMENT_CENTER
                                                      : DWRITE_TEXT_ALIGNMENT_TRAILING);
    format->SetParagraphAlignment(DWRITE_PARAGRAPH_ALIGNMENT_CENTER);
    format->SetWordWrapping(wrap ? DWRITE_WORD_WRAPPING_WRAP : DWRITE_WORD_WRAPPING_NO_WRAP);
    target_->DrawText(text.c_str(), static_cast<UINT32>(text.size()), format, area, brush(rgb, alpha),
                      D2D1_DRAW_TEXT_OPTIONS_CLIP);
}

float Canvas::textWidth(const std::wstring& text, Font font) {
    ComPtr<IDWriteTextLayout> layout;
    if (FAILED(write_->CreateTextLayout(text.c_str(), static_cast<UINT32>(text.size()),
                                        formats_[static_cast<int>(font)].Get(), 2000, 100, &layout))) {
        return 0;
    }
    layout->SetWordWrapping(DWRITE_WORD_WRAPPING_NO_WRAP);
    layout->SetTextAlignment(DWRITE_TEXT_ALIGNMENT_LEADING);
    DWRITE_TEXT_METRICS metrics;
    layout->GetMetrics(&metrics);
    return metrics.widthIncludingTrailingWhitespace;
}

void Canvas::icon(wchar_t glyph, float x, float y, float size, uint32_t rgb, float alpha) {
    int key = static_cast<int>(size);
    IDWriteTextFormat* format = nullptr;
    for (auto& entry : iconFormats_) {
        if (entry.first == key) format = entry.second.Get();
    }
    if (!format) {
        ComPtr<IDWriteTextFormat> created;
        // Fluent Icons ships with Windows 11; MDL2 has the same code points on Windows 10.
        ComPtr<IDWriteFontCollection> installed;
        write_->GetSystemFontCollection(&installed);
        UINT32 index = 0;
        BOOL fluent = FALSE;
        installed->FindFamilyName(L"Segoe Fluent Icons", &index, &fluent);
        write_->CreateTextFormat(fluent ? L"Segoe Fluent Icons" : L"Segoe MDL2 Assets", nullptr,
                                 DWRITE_FONT_WEIGHT_NORMAL, DWRITE_FONT_STYLE_NORMAL,
                                 DWRITE_FONT_STRETCH_NORMAL, size, L"en-us", &created);
        created->SetTextAlignment(DWRITE_TEXT_ALIGNMENT_CENTER);
        created->SetParagraphAlignment(DWRITE_PARAGRAPH_ALIGNMENT_CENTER);
        format = created.Get();
        iconFormats_.push_back({key, created});
    }
    target_->DrawText(&glyph, 1, format, D2D1::RectF(x - size, y - size, x + size, y + size), brush(rgb, alpha));
}

void Canvas::image(const Image& image, const D2D1_RECT_F& area, float radius) {
    if (!image) return;
    ComPtr<ID2D1RoundedRectangleGeometry> shape;
    ComPtr<ID2D1Layer> layer;
    if (radius > 0 && SUCCEEDED(factory_->CreateRoundedRectangleGeometry(
                          D2D1::RoundedRect(area, radius, radius), &shape)) &&
        SUCCEEDED(target_->CreateLayer(&layer))) {
        target_->PushLayer(D2D1::LayerParameters(area, shape.Get()), layer.Get());
        target_->DrawBitmap(image.Get(), area, 1, D2D1_BITMAP_INTERPOLATION_MODE_LINEAR);
        target_->PopLayer();
    } else {
        target_->DrawBitmap(image.Get(), area, 1, D2D1_BITMAP_INTERPOLATION_MODE_LINEAR);
    }
}

void Canvas::clip(const D2D1_RECT_F& area) {
    target_->PushAxisAlignedClip(area, D2D1_ANTIALIAS_MODE_PER_PRIMITIVE);
}

void Canvas::unclip() {
    target_->PopAxisAlignedClip();
}

Canvas::Image Canvas::fromSource(IWICBitmapSource* source) {
    ComPtr<IWICFormatConverter> converter;
    Image result;
    if (SUCCEEDED(wic_->CreateFormatConverter(&converter)) &&
        SUCCEEDED(converter->Initialize(source, GUID_WICPixelFormat32bppPBGRA, WICBitmapDitherTypeNone, nullptr,
                                        0, WICBitmapPaletteTypeMedianCut))) {
        target_->CreateBitmapFromWicBitmap(converter.Get(), nullptr, &result);
    }
    return result;
}

Canvas::Image Canvas::loadFile(const std::wstring& path) {
    ComPtr<IWICBitmapDecoder> decoder;
    ComPtr<IWICBitmapFrameDecode> frame;
    if (!wic_ || !target_ ||
        FAILED(wic_->CreateDecoderFromFilename(path.c_str(), nullptr, GENERIC_READ,
                                               WICDecodeMetadataCacheOnLoad, &decoder)) ||
        FAILED(decoder->GetFrame(0, &frame))) {
        return nullptr;
    }
    return fromSource(frame.Get());
}

Canvas::Image Canvas::loadMemory(const std::vector<uint8_t>& data) {
    ComPtr<IWICStream> stream;
    ComPtr<IWICBitmapDecoder> decoder;
    ComPtr<IWICBitmapFrameDecode> frame;
    if (!wic_ || !target_ || data.empty() || FAILED(wic_->CreateStream(&stream)) ||
        FAILED(stream->InitializeFromMemory(const_cast<BYTE*>(data.data()), static_cast<DWORD>(data.size()))) ||
        FAILED(wic_->CreateDecoderFromStream(stream.Get(), nullptr, WICDecodeMetadataCacheOnLoad, &decoder)) ||
        FAILED(decoder->GetFrame(0, &frame))) {
        return nullptr;
    }
    return fromSource(frame.Get());
}

Canvas::Image Canvas::loadIcon(HICON icon) {
    ComPtr<IWICBitmap> bitmap;
    if (!wic_ || !target_ || !icon || FAILED(wic_->CreateBitmapFromHICON(icon, &bitmap))) return nullptr;
    return fromSource(bitmap.Get());
}
