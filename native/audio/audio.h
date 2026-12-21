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

    // Push-based native output (48 kHz interleaved stereo float) for Tahap 2+
    class StreamOutput : public Backend
    {
    public:
        virtual size_t pushFrames(const float *interleavedStereo, size_t frameCount) = 0;
        virtual size_t queuedFrames() const = 0;
        virtual void clear() = 0;
        // Playback speed relative to the device clock (1.0 = as pushed; up to ±1%): holds the queue near its target.
        virtual void setRateRatio(float /*ratio*/) {}
    };

    std::unique_ptr<Backend> makeLegacySpu2Backend();
    std::unique_ptr<StreamOutput> makeAAudioOutput();
} // namespace hl::audio
