#include "audio.h"

#include <audioclient.h>
#include <mmdeviceapi.h>
#include <wrl/client.h>

#include <vector>

using Microsoft::WRL::ComPtr;

namespace {

constexpr int Rate = 48000, Channels = 2;

struct Loopback {
    ComPtr<IAudioClient> client;
    ComPtr<IAudioCaptureClient> capture;

    bool init() {
        ComPtr<IMMDeviceEnumerator> devices;
        ComPtr<IMMDevice> device;
        if (FAILED(CoCreateInstance(__uuidof(MMDeviceEnumerator), nullptr, CLSCTX_ALL, IID_PPV_ARGS(&devices))) ||
            FAILED(devices->GetDefaultAudioEndpoint(eRender, eConsole, &device)) ||
            FAILED(device->Activate(__uuidof(IAudioClient), CLSCTX_ALL, nullptr,
                                    reinterpret_cast<void**>(client.GetAddressOf())))) {
            return false;
        }
        WAVEFORMATEX format = {};
        format.wFormatTag = WAVE_FORMAT_PCM;
        format.nChannels = Channels;
        format.nSamplesPerSec = Rate;
        format.wBitsPerSample = 16;
        format.nBlockAlign = Channels * 2;
        format.nAvgBytesPerSec = Rate * format.nBlockAlign;
        DWORD flags = AUDCLNT_STREAMFLAGS_LOOPBACK | AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM |
                      AUDCLNT_STREAMFLAGS_SRC_DEFAULT_QUALITY;
        return SUCCEEDED(client->Initialize(AUDCLNT_SHAREMODE_SHARED, flags, 2000000, 0, &format, nullptr)) &&
               SUCCEEDED(client->GetService(IID_PPV_ARGS(&capture))) && SUCCEEDED(client->Start());
    }

    // Appends what has been played since the last call. False if the output device changed.
    bool read(std::vector<uint8_t>& out) {
        UINT32 frames = 0;
        HRESULT hr;
        while (SUCCEEDED(hr = capture->GetNextPacketSize(&frames)) && frames > 0) {
            BYTE* data;
            DWORD flags;
            if (FAILED(hr = capture->GetBuffer(&data, &frames, &flags, nullptr, nullptr))) break;
            if (!(flags & AUDCLNT_BUFFERFLAGS_SILENT)) {
                out.insert(out.end(), data, data + frames * Channels * 2);
            }
            capture->ReleaseBuffer(frames);
        }
        return SUCCEEDED(hr);
    }
};

}  // namespace

void Audio::start() {
    stop();
    running_ = true;
    thread_ = std::thread([this] { run(); });
}

void Audio::stop() {
    running_ = false;
    if (thread_.joinable()) thread_.join();
}

void Audio::run() {
    CoInitializeEx(nullptr, COINIT_MULTITHREADED);
    while (running_) {
        Loopback loopback;
        if (link_.state() != Link::State::Connected || !loopback.init()) {
            Sleep(200);
            continue;
        }
        unsigned generation = link_.generation();
        uint8_t format[5];
        putBig(format, Rate, 4);
        format[4] = Channels;
        link_.send(proto::AudioStart, format, sizeof(format));

        std::vector<uint8_t> chunk;
        while (running_ && link_.generation() == generation && loopback.read(chunk)) {
            if (!chunk.empty()) {
                link_.send(proto::AudioData, chunk.data(), chunk.size());
                chunk.clear();
            }
            Sleep(10);
        }
    }
    link_.send(proto::AudioStop);
    CoUninitialize();
}
