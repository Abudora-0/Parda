#pragma once

#include "common.h"

#include <d3d11.h>
#include <mfapi.h>
#include <mftransform.h>
#include <wrl/client.h>

#include <vector>

// H.264 on the GPU's hardware encoder (Media Foundation), tuned for low latency.
class Encoder {
public:
    bool init(ID3D11Device* device, int width, int height, int fps, int bitrate);
    ~Encoder();

    // Encodes one NV12 texture. Returns false if the encoder failed.
    bool encode(ID3D11Texture2D* texture, uint64_t ptsUs, std::vector<uint8_t>& out, uint64_t& outPtsUs);

private:
    bool setTypes(int width, int height, int fps, int bitrate);
    bool readOutput(std::vector<uint8_t>& out, uint64_t& outPtsUs);
    bool pump();

    Microsoft::WRL::ComPtr<IMFTransform> transform_;
    Microsoft::WRL::ComPtr<IMFMediaEventGenerator> events_;
    Microsoft::WRL::ComPtr<IMFDXGIDeviceManager> manager_;
    DWORD inputId_ = 0, outputId_ = 0;
    int fps_ = 60;
    int needInput_ = 0;
    int haveOutput_ = 0;
};
