#include "cast.h"
#include "encoder.h"

#include <d3d10.h>
#include <dxgi1_2.h>
#include <mmsystem.h>

#include <algorithm>
#include <deque>

using Microsoft::WRL::ComPtr;

namespace {

// Extra copies of a still screen, so the encoder can sharpen it after motion stops.
constexpr int RefineFrames = 8;
constexpr size_t MaxInFlight = 3;
constexpr int StreamWidth = 1280, StreamHeight = 720;

// Desktop duplication -> cursor -> scale and convert on the GPU -> NV12 for the encoder.
class Grabber {
public:
    bool init(int width, int height, int monitor) {
        width_ = width;
        height_ = height;
        ComPtr<IDXGIFactory1> factory;
        if (FAILED(CreateDXGIFactory1(IID_PPV_ARGS(&factory)))) return false;
        // The primary screen is number 0, the others follow in the order Windows lists them.
        ComPtr<IDXGIAdapter1> adapter, chosenAdapter;
        ComPtr<IDXGIOutput> output;
        int other = 0;
        for (UINT a = 0; factory->EnumAdapters1(a, &adapter) == S_OK; a++) {
            ComPtr<IDXGIOutput> candidate;
            for (UINT o = 0; adapter->EnumOutputs(o, &candidate) == S_OK; o++) {
                DXGI_OUTPUT_DESC description;
                candidate->GetDesc(&description);
                if (!description.AttachedToDesktop) continue;
                bool primary = description.DesktopCoordinates.left == 0 && description.DesktopCoordinates.top == 0;
                int number = primary ? 0 : ++other;
                if (number == monitor || (primary && !output)) {
                    output = candidate;
                    chosenAdapter = adapter;
                    screen_ = description;
                }
            }
        }
        adapter = chosenAdapter;
        if (!output) return false;

        if (FAILED(D3D11CreateDevice(adapter.Get(), D3D_DRIVER_TYPE_UNKNOWN, nullptr,
                                     D3D11_CREATE_DEVICE_BGRA_SUPPORT | D3D11_CREATE_DEVICE_VIDEO_SUPPORT,
                                     nullptr, 0, D3D11_SDK_VERSION, &device_, nullptr, &context_))) {
            return false;
        }
        ComPtr<ID3D10Multithread> threading;
        if (SUCCEEDED(device_.As(&threading))) threading->SetMultithreadProtected(TRUE);

        ComPtr<IDXGIOutput1> output1;
        if (FAILED(output.As(&output1)) || FAILED(output1->DuplicateOutput(device_.Get(), &duplication_))) {
            logLine("screen capture not available right now");
            return false;
        }
        DXGI_OUTDUPL_DESC description;
        duplication_->GetDesc(&description);
        return initProcessor(description.ModeDesc.Width, description.ModeDesc.Height,
                             description.ModeDesc.Format);
    }

    ID3D11Device* device() { return device_.Get(); }

    // Waits up to timeoutMs for the screen or mouse to change. Returns false if capture was lost.
    bool wait(UINT timeoutMs, bool& changed) {
        DXGI_OUTDUPL_FRAME_INFO info;
        ComPtr<IDXGIResource> resource;
        HRESULT hr = duplication_->AcquireNextFrame(timeoutMs, &info, &resource);
        if (hr == DXGI_ERROR_WAIT_TIMEOUT) return true;
        if (FAILED(hr)) return false;
        if (info.LastPresentTime.QuadPart || !haveImage_) {
            ComPtr<ID3D11Texture2D> frame;
            if (SUCCEEDED(resource.As(&frame))) {
                context_->CopyResource(desktop_.Get(), frame.Get());
                haveImage_ = true;
                changed = true;
            }
        }
        if (info.LastMouseUpdateTime.QuadPart) changed = true;
        duplication_->ReleaseFrame();
        return true;
    }

    // The next NV12 frame for the encoder, or null before the first screen image.
    ID3D11Texture2D* render() {
        if (!haveImage_) return nullptr;
        context_->CopyResource(composed_.Get(), desktop_.Get());
        drawCursor();
        next_ = (next_ + 1) % 2;
        D3D11_VIDEO_PROCESSOR_STREAM stream = {};
        stream.Enable = TRUE;
        stream.pInputSurface = inputView_.Get();
        if (FAILED(videoContext_->VideoProcessorBlt(processor_.Get(), outputViews_[next_].Get(), 0, 1, &stream))) {
            return nullptr;
        }
        return frames_[next_].Get();
    }

private:
    bool initProcessor(UINT screenWidth, UINT screenHeight, DXGI_FORMAT format) {
        D3D11_TEXTURE2D_DESC texture = {};
        texture.Width = screenWidth;
        texture.Height = screenHeight;
        texture.MipLevels = 1;
        texture.ArraySize = 1;
        texture.Format = format;
        texture.SampleDesc.Count = 1;
        texture.BindFlags = D3D11_BIND_RENDER_TARGET | D3D11_BIND_SHADER_RESOURCE;
        if (FAILED(device_->CreateTexture2D(&texture, nullptr, &desktop_))) return false;
        texture.MiscFlags = D3D11_RESOURCE_MISC_GDI_COMPATIBLE;
        if (FAILED(device_->CreateTexture2D(&texture, nullptr, &composed_))) return false;

        if (FAILED(device_.As(&videoDevice_)) || FAILED(context_.As(&videoContext_))) return false;
        D3D11_VIDEO_PROCESSOR_CONTENT_DESC content = {};
        content.InputFrameFormat = D3D11_VIDEO_FRAME_FORMAT_PROGRESSIVE;
        content.InputWidth = screenWidth;
        content.InputHeight = screenHeight;
        content.OutputWidth = width_;
        content.OutputHeight = height_;
        content.Usage = D3D11_VIDEO_USAGE_PLAYBACK_NORMAL;
        if (FAILED(videoDevice_->CreateVideoProcessorEnumerator(&content, &enumerator_)) ||
            FAILED(videoDevice_->CreateVideoProcessor(enumerator_.Get(), 0, &processor_))) {
            return false;
        }
        D3D11_VIDEO_PROCESSOR_INPUT_VIEW_DESC input = {};
        input.ViewDimension = D3D11_VPIV_DIMENSION_TEXTURE2D;
        if (FAILED(videoDevice_->CreateVideoProcessorInputView(composed_.Get(), enumerator_.Get(), &input,
                                                              &inputView_))) {
            return false;
        }
        texture.Width = width_;
        texture.Height = height_;
        texture.Format = DXGI_FORMAT_NV12;
        texture.BindFlags = D3D11_BIND_RENDER_TARGET;
        texture.MiscFlags = 0;
        D3D11_VIDEO_PROCESSOR_OUTPUT_VIEW_DESC output = {};
        output.ViewDimension = D3D11_VPOV_DIMENSION_TEXTURE2D;
        for (int i = 0; i < 2; i++) {
            if (FAILED(device_->CreateTexture2D(&texture, nullptr, &frames_[i])) ||
                FAILED(videoDevice_->CreateVideoProcessorOutputView(frames_[i].Get(), enumerator_.Get(), &output,
                                                                   &outputViews_[i]))) {
                return false;
            }
        }

        // Full-range RGB in, limited-range BT.709 out, which is what TV decoders expect.
        D3D11_VIDEO_PROCESSOR_COLOR_SPACE rgb = {};
        D3D11_VIDEO_PROCESSOR_COLOR_SPACE yuv = {};
        yuv.YCbCr_Matrix = 1;
        yuv.Nominal_Range = D3D11_VIDEO_PROCESSOR_NOMINAL_RANGE_16_235;
        videoContext_->VideoProcessorSetStreamColorSpace(processor_.Get(), 0, &rgb);
        videoContext_->VideoProcessorSetOutputColorSpace(processor_.Get(), &yuv);

        // Keep the screen's shape, with black bars if it differs from the TV's.
        LONG fitWidth = width_;
        LONG fitHeight = static_cast<LONG>(static_cast<uint64_t>(width_) * screenHeight / screenWidth);
        if (fitHeight > height_) {
            fitHeight = height_;
            fitWidth = static_cast<LONG>(static_cast<uint64_t>(height_) * screenWidth / screenHeight);
        }
        RECT target = {(width_ - fitWidth) / 2, (height_ - fitHeight) / 2, 0, 0};
        target.right = target.left + fitWidth;
        target.bottom = target.top + fitHeight;
        videoContext_->VideoProcessorSetStreamDestRect(processor_.Get(), 0, TRUE, &target);
        return true;
    }

    void drawCursor() {
        CURSORINFO cursor = {sizeof(cursor)};
        if (!GetCursorInfo(&cursor) || !(cursor.flags & CURSOR_SHOWING)) return;
        ICONINFO icon;
        if (!GetIconInfo(cursor.hCursor, &icon)) return;
        if (icon.hbmColor) DeleteObject(icon.hbmColor);
        if (icon.hbmMask) DeleteObject(icon.hbmMask);
        ComPtr<IDXGISurface1> surface;
        HDC dc;
        if (FAILED(composed_.As(&surface)) || FAILED(surface->GetDC(FALSE, &dc))) return;
        DrawIconEx(dc, cursor.ptScreenPos.x - screen_.DesktopCoordinates.left - icon.xHotspot,
                   cursor.ptScreenPos.y - screen_.DesktopCoordinates.top - icon.yHotspot,
                   cursor.hCursor, 0, 0, 0, nullptr, DI_NORMAL);
        surface->ReleaseDC(nullptr);
    }

    int width_ = 0, height_ = 0, next_ = 0;
    bool haveImage_ = false;
    DXGI_OUTPUT_DESC screen_ = {};
    ComPtr<ID3D11Device> device_;
    ComPtr<ID3D11DeviceContext> context_;
    ComPtr<IDXGIOutputDuplication> duplication_;
    ComPtr<ID3D11Texture2D> desktop_, composed_, frames_[2];
    ComPtr<ID3D11VideoDevice> videoDevice_;
    ComPtr<ID3D11VideoContext> videoContext_;
    ComPtr<ID3D11VideoProcessorEnumerator> enumerator_;
    ComPtr<ID3D11VideoProcessor> processor_;
    ComPtr<ID3D11VideoProcessorInputView> inputView_;
    ComPtr<ID3D11VideoProcessorOutputView> outputViews_[2];
};

}  // namespace

void Cast::start(int fps, int bitrate, int monitor) {
    stop();
    running_ = true;
    link_.keepAlive(true);
    thread_ = std::thread([this, fps, bitrate, monitor] { run(fps, bitrate, monitor); });
}

void Cast::stop() {
    running_ = false;
    if (thread_.joinable()) thread_.join();
    link_.keepAlive(false);
}

CastStats Cast::stats() const {
    std::lock_guard<std::mutex> lock(mutex_);
    return stats_;
}

void Cast::run(int fps, int bitrate, int monitor) {
    CoInitializeEx(nullptr, COINIT_MULTITHREADED);
    timeBeginPeriod(1);
    logLine("cast started: %d fps, %d kbps", fps, bitrate / 1000);
    const uint64_t interval = 1000000 / fps;

    // Each pass builds a fresh pipeline: after a reconnect, a screen mode change or an error.
    while (running_) {
        if (link_.state() != Link::State::Connected) {
            Sleep(100);
            continue;
        }
        unsigned generation = link_.generation();
        unsigned errors = link_.tvErrors();
        Grabber grabber;
        Encoder encoder;
        if (!grabber.init(StreamWidth, StreamHeight, monitor) ||
            !encoder.init(grabber.device(), StreamWidth, StreamHeight, fps, bitrate)) {
            Sleep(1000);
            continue;
        }
        uint8_t size[4];
        putBig(size, StreamWidth, 2);
        putBig(size + 2, StreamHeight, 2);
        link_.send(proto::VideoStart, size, sizeof(size));

        std::deque<uint64_t> inFlight;
        std::vector<uint8_t> frame, message;
        bool changed = true;
        int refine = 0, frames = 0;
        size_t bytes = 0;
        uint64_t next = nowUs(), report = next, waiting = 0;
        link_.takeLatencies();

        while (running_ && link_.generation() == generation && link_.tvErrors() == errors) {
            uint64_t now = nowUs();
            UINT timeout = next > now ? static_cast<UINT>((next - now) / 1000) : (changed || refine ? 0 : 16);
            if (!grabber.wait(std::max<UINT>(timeout, 1), changed)) {
                logLine("screen capture lost, restarting");
                break;
            }

            now = nowUs();
            while (!inFlight.empty() && inFlight.front() <= link_.shownPts()) inFlight.pop_front();

            // Do not let frames pile up if the network or TV falls behind.
            if (inFlight.size() >= MaxInFlight) {
                if (!waiting) waiting = now;
                if (now - waiting > 2000000) {
                    logLine("TV stopped showing frames, restarting");
                    break;
                }
            } else {
                waiting = 0;
            }

            if (now >= next && (changed || refine > 0) && inFlight.size() < MaxInFlight) {
                ID3D11Texture2D* texture = grabber.render();
                if (texture) {
                    refine = changed ? RefineFrames : refine - 1;
                    changed = false;
                    uint64_t pts = 0;
                    if (!encoder.encode(texture, now, frame, pts)) {
                        logLine("encoder failed, restarting");
                        break;
                    }
                    if (!frame.empty()) {
                        message.resize(8 + frame.size());
                        putBig(message.data(), pts, 8);
                        std::copy(frame.begin(), frame.end(), message.begin() + 8);
                        if (!link_.send(proto::VideoFrame, message.data(), message.size())) break;
                        inFlight.push_back(pts);
                        frames++;
                        bytes += frame.size();
                    }
                    next = std::max(next + interval, now);
                }
            }

            if (now - report >= 2000000) {
                std::vector<uint32_t> latencies = link_.takeLatencies();
                std::sort(latencies.begin(), latencies.end());
                CastStats stats;
                stats.fps = static_cast<int>(frames * 1000000ull / (now - report));
                stats.kbps = static_cast<int>(bytes * 8000ull / (now - report));
                int p95 = 0;
                if (!latencies.empty()) {
                    stats.latencyMs = latencies[latencies.size() / 2] / 1000;
                    p95 = latencies[latencies.size() * 95 / 100] / 1000;
                }
                logLine("cast: %d fps, %d kbps, latency median %d ms, 95%% %d ms, ping %d ms",
                        stats.fps, stats.kbps, stats.latencyMs, p95, link_.pingMs());
                {
                    std::lock_guard<std::mutex> lock(mutex_);
                    stats_ = stats;
                }
                if (window_) PostMessageW(window_, message_, 0, 0);
                frames = 0;
                bytes = 0;
                report = now;
            }
        }
        if (running_) Sleep(300);
    }
    link_.send(proto::VideoStop);
    logLine("cast stopped");
    timeEndPeriod(1);
    CoUninitialize();
}
