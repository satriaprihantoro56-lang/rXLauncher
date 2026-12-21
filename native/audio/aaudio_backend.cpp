#include "audio/audio.h"

#include <algorithm>
#include <array>
#include <atomic>
#include <cstring>

#if defined(HL_SEAM_AAUDIO) && defined(__ANDROID__)
#include <aaudio/AAudio.h>
#endif

namespace hl::audio
{
    namespace
    {
        // Lock-free SPSC ring buffer for 48 kHz interleaved stereo float (~200 ms capacity).
        // Power-of-two frame count so wrapping uses a cheap bitmask.
        constexpr size_t kRingFrames = 16384; // ~341 ms @ 48 kHz
        constexpr size_t kRingMask = kRingFrames - 1;

        class AAudioOutput final : public StreamOutput
        {
        public:
            ~AAudioOutput() override { closeStream(); }

            void install() override
            {
#if defined(HL_SEAM_AAUDIO) && defined(__ANDROID__)
                if (m_stream != nullptr)
                    return;
                AAudioStreamBuilder *builder = nullptr;
                if (AAudio_createStreamBuilder(&builder) != AAUDIO_OK || builder == nullptr)
                    return;
                AAudioStreamBuilder_setDirection(builder, AAUDIO_DIRECTION_OUTPUT);
                AAudioStreamBuilder_setSampleRate(builder, static_cast<int32_t>(kSampleRate));
                AAudioStreamBuilder_setChannelCount(builder, static_cast<int32_t>(kChannels));
                AAudioStreamBuilder_setFormat(builder, AAUDIO_FORMAT_PCM_FLOAT);
                AAudioStreamBuilder_setPerformanceMode(builder, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
                AAudioStreamBuilder_setSharingMode(builder, AAUDIO_SHARING_MODE_SHARED);
                AAudioStreamBuilder_setDataCallback(builder, &AAudioOutput::dataCallback, this);
                if (AAudioStreamBuilder_openStream(builder, &m_stream) == AAUDIO_OK && m_stream != nullptr)
                {
                    AAudioStream_requestStart(m_stream);
                }
                AAudioStreamBuilder_delete(builder);
#endif
            }

            void setPaused(bool paused) override
            {
                m_paused.store(paused, std::memory_order_release);
#if defined(HL_SEAM_AAUDIO) && defined(__ANDROID__)
                if (m_stream != nullptr)
                {
                    if (paused)
                        AAudioStream_requestPause(m_stream);
                    else
                        AAudioStream_requestStart(m_stream);
                }
#endif
            }

            const char *backendName() const override
            {
#if defined(HL_SEAM_AAUDIO) && defined(__ANDROID__)
                return "native-aaudio-float48k";
#else
                return "native-aaudio-ring-stub";
#endif
            }

            size_t pushFrames(const float *interleavedStereo, size_t frameCount) override
            {
                if (interleavedStereo == nullptr || frameCount == 0)
                    return 0;
                const size_t w = m_write.load(std::memory_order_relaxed);
                const size_t r = m_read.load(std::memory_order_acquire);
                const size_t avail = kRingFrames - (w - r);
                const size_t toWrite = std::min(frameCount, avail);
                for (size_t i = 0; i < toWrite; ++i)
                {
                    const size_t dst = ((w + i) & kRingMask) * kChannels;
                    m_ring[dst] = interleavedStereo[i * kChannels];
                    m_ring[dst + 1] = interleavedStereo[i * kChannels + 1];
                }
                m_write.store(w + toWrite, std::memory_order_release);
                return toWrite;
            }

            size_t queuedFrames() const override
            {
                const size_t w = m_write.load(std::memory_order_acquire);
                const size_t r = m_read.load(std::memory_order_relaxed);
                return w - r;
            }

            void clear() override
            {
                // Request consumer-side drain to keep m_read single-writer (SPSC-safe with AAudio callback).
#if defined(HL_SEAM_AAUDIO) && defined(__ANDROID__)
                m_clearPending.store(true, std::memory_order_release);
#else
                m_read.store(m_write.load(std::memory_order_acquire), std::memory_order_release);
#endif
            }

        private:
            void pullFrames(float *out, size_t frameCount)
            {
                if (m_clearPending.exchange(false, std::memory_order_acq_rel))
                    m_read.store(m_write.load(std::memory_order_acquire), std::memory_order_release);
                if (m_paused.load(std::memory_order_acquire))
                {
                    std::memset(out, 0, frameCount * kChannels * sizeof(float));
                    return;
                }
                const size_t r = m_read.load(std::memory_order_relaxed);
                const size_t w = m_write.load(std::memory_order_acquire);
                const size_t avail = w - r;
                const size_t toRead = std::min(frameCount, avail);
                for (size_t i = 0; i < toRead; ++i)
                {
                    const size_t src = ((r + i) & kRingMask) * kChannels;
                    out[i * kChannels] = m_ring[src];
                    out[i * kChannels + 1] = m_ring[src + 1];
                }
                if (toRead < frameCount)
                {
                    std::memset(out + toRead * kChannels, 0, (frameCount - toRead) * kChannels * sizeof(float));
                }
                m_read.store(r + toRead, std::memory_order_release);
            }

            void closeStream()
            {
#if defined(HL_SEAM_AAUDIO) && defined(__ANDROID__)
                if (m_stream != nullptr)
                {
                    AAudioStream_close(m_stream);
                    m_stream = nullptr;
                }
#endif
            }

#if defined(HL_SEAM_AAUDIO) && defined(__ANDROID__)
            static aaudio_data_callback_result_t dataCallback(AAudioStream *, void *userData, void *audioData, int32_t numFrames)
            {
                auto *self = static_cast<AAudioOutput *>(userData);
                if (numFrames > 0)
                    self->pullFrames(static_cast<float *>(audioData), static_cast<size_t>(numFrames));
                return AAUDIO_CALLBACK_RESULT_CONTINUE;
            }
            AAudioStream *m_stream = nullptr;
#endif

            std::array<float, kRingFrames * kChannels> m_ring{};
            std::atomic<size_t> m_read{0};
            std::atomic<size_t> m_write{0};
            std::atomic<bool> m_paused{false};
            std::atomic<bool> m_clearPending{false};
        };
    } // namespace

    std::unique_ptr<StreamOutput> makeAAudioOutput()
    {
        return std::make_unique<AAudioOutput>();
    }
} // namespace hl::audio
