#include "encoder.h"

#include <codecapi.h>
#include <mferror.h>
#include <mfidl.h>
#include <icodecapi.h>

using Microsoft::WRL::ComPtr;

namespace {

void setCodecValue(ICodecAPI* codec, const GUID& key, ULONG value) {
    VARIANT v = {};
    v.vt = VT_UI4;
    v.ulVal = value;
    codec->SetValue(&key, &v);
}

void setCodecFlag(ICodecAPI* codec, const GUID& key) {
    VARIANT v = {};
    v.vt = VT_BOOL;
    v.boolVal = VARIANT_TRUE;
    codec->SetValue(&key, &v);
}

bool hasSps(const uint8_t* data, size_t size) {
    for (size_t i = 0; i + 3 < size && i < 256; i++) {
        if (data[i] == 0 && data[i + 1] == 0 && data[i + 2] == 1 && (data[i + 3] & 0x1f) == 7) return true;
    }
    return false;
}

}  // namespace

bool Encoder::init(ID3D11Device* device, int width, int height, int fps, int bitrate) {
    fps_ = fps;
    MFT_REGISTER_TYPE_INFO input = {MFMediaType_Video, MFVideoFormat_NV12};
    MFT_REGISTER_TYPE_INFO output = {MFMediaType_Video, MFVideoFormat_H264};
    IMFActivate** found = nullptr;
    UINT32 count = 0;
    if (FAILED(MFTEnumEx(MFT_CATEGORY_VIDEO_ENCODER, MFT_ENUM_FLAG_HARDWARE | MFT_ENUM_FLAG_SORTANDFILTER,
                         &input, &output, &found, &count)) || count == 0) {
        logLine("no hardware H.264 encoder");
        return false;
    }
    HRESULT hr = found[0]->ActivateObject(IID_PPV_ARGS(&transform_));
    for (UINT32 i = 0; i < count; i++) found[i]->Release();
    CoTaskMemFree(found);
    if (FAILED(hr)) return false;

    ComPtr<IMFAttributes> attributes;
    if (FAILED(transform_->GetAttributes(&attributes))) return false;
    attributes->SetUINT32(MF_TRANSFORM_ASYNC_UNLOCK, TRUE);
    attributes->SetUINT32(MF_LOW_LATENCY, TRUE);

    UINT token = 0;
    if (FAILED(MFCreateDXGIDeviceManager(&token, &manager_)) || FAILED(manager_->ResetDevice(device, token)) ||
        FAILED(transform_->ProcessMessage(MFT_MESSAGE_SET_D3D_MANAGER,
                                          reinterpret_cast<ULONG_PTR>(manager_.Get())))) {
        logLine("encoder rejected the graphics device");
        return false;
    }
    if (FAILED(transform_->GetStreamIDs(1, &inputId_, 1, &outputId_))) inputId_ = outputId_ = 0;

    ComPtr<ICodecAPI> codec;
    if (SUCCEEDED(transform_.As(&codec))) {
        setCodecFlag(codec.Get(), CODECAPI_AVLowLatencyMode);
        setCodecValue(codec.Get(), CODECAPI_AVEncCommonRateControlMode, eAVEncCommonRateControlMode_CBR);
        setCodecValue(codec.Get(), CODECAPI_AVEncCommonMeanBitRate, bitrate);
        setCodecValue(codec.Get(), CODECAPI_AVEncMPVDefaultBPictureCount, 0);
        setCodecValue(codec.Get(), CODECAPI_AVEncMPVGOPSize, fps * 10);
    }
    if (!setTypes(width, height, fps, bitrate)) {
        logLine("encoder rejected %dx%d at %d fps", width, height, fps);
        return false;
    }
    if (FAILED(transform_.As(&events_))) return false;
    transform_->ProcessMessage(MFT_MESSAGE_NOTIFY_BEGIN_STREAMING, 0);
    transform_->ProcessMessage(MFT_MESSAGE_NOTIFY_START_OF_STREAM, 0);
    return true;
}

Encoder::~Encoder() {
    if (!transform_) return;
    transform_->ProcessMessage(MFT_MESSAGE_NOTIFY_END_OF_STREAM, 0);
    ComPtr<IMFShutdown> shutdown;
    if (SUCCEEDED(transform_.As(&shutdown))) shutdown->Shutdown();
}

bool Encoder::setTypes(int width, int height, int fps, int bitrate) {
    ComPtr<IMFMediaType> output;
    MFCreateMediaType(&output);
    output->SetGUID(MF_MT_MAJOR_TYPE, MFMediaType_Video);
    output->SetGUID(MF_MT_SUBTYPE, MFVideoFormat_H264);
    output->SetUINT32(MF_MT_AVG_BITRATE, bitrate);
    output->SetUINT32(MF_MT_INTERLACE_MODE, MFVideoInterlace_Progressive);
    output->SetUINT32(MF_MT_MPEG2_PROFILE, eAVEncH264VProfile_High);
    MFSetAttributeSize(output.Get(), MF_MT_FRAME_SIZE, width, height);
    MFSetAttributeRatio(output.Get(), MF_MT_FRAME_RATE, fps, 1);
    MFSetAttributeRatio(output.Get(), MF_MT_PIXEL_ASPECT_RATIO, 1, 1);
    if (FAILED(transform_->SetOutputType(outputId_, output.Get(), 0))) return false;

    ComPtr<IMFMediaType> input;
    MFCreateMediaType(&input);
    input->SetGUID(MF_MT_MAJOR_TYPE, MFMediaType_Video);
    input->SetGUID(MF_MT_SUBTYPE, MFVideoFormat_NV12);
    input->SetUINT32(MF_MT_INTERLACE_MODE, MFVideoInterlace_Progressive);
    MFSetAttributeSize(input.Get(), MF_MT_FRAME_SIZE, width, height);
    MFSetAttributeRatio(input.Get(), MF_MT_FRAME_RATE, fps, 1);
    MFSetAttributeRatio(input.Get(), MF_MT_PIXEL_ASPECT_RATIO, 1, 1);
    return SUCCEEDED(transform_->SetInputType(inputId_, input.Get(), 0));
}

// Takes one pending event from the asynchronous encoder, if there is one.
bool Encoder::pump() {
    ComPtr<IMFMediaEvent> event;
    HRESULT hr = events_->GetEvent(MF_EVENT_FLAG_NO_WAIT, &event);
    if (hr == MF_E_NO_EVENTS_AVAILABLE) {
        Sleep(1);
        return true;
    }
    if (FAILED(hr)) return false;
    MediaEventType type = MEUnknown;
    event->GetType(&type);
    if (type == METransformNeedInput) needInput_++;
    if (type == METransformHaveOutput) haveOutput_++;
    return type != MEError;
}

bool Encoder::encode(ID3D11Texture2D* texture, uint64_t ptsUs, std::vector<uint8_t>& out, uint64_t& outPtsUs) {
    out.clear();
    ComPtr<IMFMediaBuffer> buffer;
    ComPtr<IMFSample> sample;
    if (FAILED(MFCreateDXGISurfaceBuffer(__uuidof(ID3D11Texture2D), texture, 0, FALSE, &buffer)) ||
        FAILED(MFCreateSample(&sample))) {
        return false;
    }
    ComPtr<IMF2DBuffer> flat;
    DWORD length = 0;
    if (SUCCEEDED(buffer.As(&flat))) flat->GetContiguousLength(&length);
    buffer->SetCurrentLength(length);
    sample->AddBuffer(buffer.Get());
    sample->SetSampleTime(ptsUs * 10);
    sample->SetSampleDuration(10000000 / fps_);

    // Outputs have to be drained even while waiting to submit, or the encoder stops asking for input.
    bool submitted = false;
    uint64_t deadline = nowUs() + 1000000;
    while (!submitted || haveOutput_ > 0 || out.empty()) {
        if (haveOutput_ > 0) {
            haveOutput_--;
            if (!readOutput(out, outPtsUs)) return false;
        } else if (!submitted && needInput_ > 0) {
            HRESULT hr = transform_->ProcessInput(inputId_, sample.Get(), 0);
            if (FAILED(hr)) {
                logLine("encoder input failed: 0x%08lx", static_cast<unsigned long>(hr));
                return false;
            }
            needInput_--;
            submitted = true;
            // Low-latency mode gives one frame out per frame in. A late one comes with the next call.
            deadline = nowUs() + 100000;
        } else if (nowUs() > deadline) {
            if (!submitted) logLine("encoder never asked for a frame");
            return submitted;
        } else if (!pump()) {
            return false;
        }
    }
    return true;
}

bool Encoder::readOutput(std::vector<uint8_t>& out, uint64_t& outPtsUs) {
    MFT_OUTPUT_DATA_BUFFER data = {outputId_, nullptr, 0, nullptr};
    DWORD status = 0;
    HRESULT hr = transform_->ProcessOutput(0, 1, &data, &status);
    if (data.pEvents) data.pEvents->Release();
    if (hr == MF_E_TRANSFORM_STREAM_CHANGE) {
        ComPtr<IMFMediaType> type;
        if (FAILED(transform_->GetOutputAvailableType(outputId_, 0, &type))) return false;
        return SUCCEEDED(transform_->SetOutputType(outputId_, type.Get(), 0));
    }
    if (FAILED(hr) || !data.pSample) {
        logLine("encoder output failed: 0x%08lx", static_cast<unsigned long>(hr));
        return false;
    }

    ComPtr<IMFSample> sample;
    sample.Attach(data.pSample);
    LONGLONG time = 0;
    sample->GetSampleTime(&time);
    outPtsUs = time / 10;

    ComPtr<IMFMediaBuffer> buffer;
    BYTE* bytes = nullptr;
    DWORD size = 0;
    if (FAILED(sample->ConvertToContiguousBuffer(&buffer)) || FAILED(buffer->Lock(&bytes, nullptr, &size))) {
        return false;
    }
    // The TV needs SPS/PPS in the stream before the first key frame.
    if (MFGetAttributeUINT32(sample.Get(), MFSampleExtension_CleanPoint, 0) && !hasSps(bytes, size)) {
        ComPtr<IMFMediaType> type;
        UINT32 headerSize = 0;
        if (SUCCEEDED(transform_->GetOutputCurrentType(outputId_, &type)) &&
            SUCCEEDED(type->GetBlobSize(MF_MT_MPEG_SEQUENCE_HEADER, &headerSize))) {
            size_t at = out.size();
            out.resize(at + headerSize);
            type->GetBlob(MF_MT_MPEG_SEQUENCE_HEADER, out.data() + at, headerSize, nullptr);
        }
    }
    out.insert(out.end(), bytes, bytes + size);
    buffer->Unlock();
    return true;
}
