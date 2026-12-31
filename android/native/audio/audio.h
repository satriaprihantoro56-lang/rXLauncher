#pragma once

#include <cstddef>
#include <cstdint>
#include <memory>

namespace hl::audio
{
    constexpr uint32_t kSampleRate = 48000;
    constexpr uint32_t kChannels = 2;

    class Backend
    {
    public:
        virtual ~Backend() = default;

        virtual void install() = 0;
        virtual void setPaused(bool paused) = 0;
        virtual const char *backendName() const = 0;
    };

    class StreamOutput : public Backend
    {
    public:
        virtual size_t pushFrames(const float *interleavedStereo, size_t frameCount) = 0;
        virtual size_t queuedFrames() const = 0;
        virtual void clear() = 0;
        virtual void setRateRatio(float ) {}
        virtual uint32_t underruns() const { return 0; }
    };

    std::unique_ptr<Backend> makeLegacySpu2Backend();
    std::unique_ptr<StreamOutput> makeAAudioOutput();
}
