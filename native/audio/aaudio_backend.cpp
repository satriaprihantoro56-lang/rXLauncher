#include "audio/audio.h"

#include <algorithm>
#include <array>
#include <atomic>
#include <cstring>
#include <mutex>
#include <thread>

#if defined(HL_SEAM_AAUDIO) && defined(__ANDROID__)
#include <aaudio/AAudio.h>
#include <android/log.h>
#endif

namespace hl::audio
{
    namespace
    {
        // Lock-free SPSC ring buffer for 48 kHz interleaved stereo float. The producer is the IOP thread (pushFrames), the
        // consumer AAudio's data callback. Power-of-two frame count so wrapping uses a cheap bitmask.
        constexpr size_t kRingFrames = 32768; // ~682 ms @ 48 kHz
        constexpr size_t kRingMask = kRingFrames - 1;

        class AAudioOutput final : public StreamOutput
        {
        public:
            ~AAudioOutput() override { closeStream(); }

            void install() override
            {
#if defined(HL_SEAM_AAUDIO) && defined(__ANDROID__)
                std::lock_guard<std::mutex> lk(m_streamMtx);
                if (m_stream == nullptr)
                    openStreamLocked();
#endif
            }

            void setPaused(bool paused) override
            {
                m_paused.store(paused, std::memory_order_release);
#if defined(HL_SEAM_AAUDIO) && defined(__ANDROID__)
                std::lock_guard<std::mutex> lk(m_streamMtx);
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

            void setRateRatio(float ratio) override
            {
                m_ratio.store(std::clamp(ratio, 0.98f, 1.02f), std::memory_order_relaxed);
            }

        private:
            void pullFrames(float *out, size_t frameCount)
            {
                if (m_clearPending.exchange(false, std::memory_order_acq_rel))
                {
                    m_read.store(m_write.load(std::memory_order_acquire), std::memory_order_release);
                    m_phase = 0.0;
                }
                if (m_paused.load(std::memory_order_acquire))
                {
                    std::memset(out, 0, frameCount * kChannels * sizeof(float));
                    return;
                }
                const size_t r = m_read.load(std::memory_order_relaxed);
                const size_t w = m_write.load(std::memory_order_acquire);
                const size_t avail = w - r;
                const double ratio = static_cast<double>(m_ratio.load(std::memory_order_relaxed));
                if (ratio == 1.0 && m_phase == 0.0)
                {   // (the common case: frames as they came)
                    const size_t toRead = std::min(frameCount, avail);
                    for (size_t i = 0; i < toRead; ++i)
                    {
                        const size_t src = ((r + i) & kRingMask) * kChannels;
                        out[i * kChannels] = m_ring[src];
                        out[i * kChannels + 1] = m_ring[src + 1];
                    }
                    if (toRead < frameCount)
                    {
                        float tailL = toRead > 0 ? out[(toRead - 1) * kChannels] : 0.0f;
                        float tailR = toRead > 0 ? out[(toRead - 1) * kChannels + 1] : 0.0f;
                        for (size_t i = toRead; i < frameCount; ++i)
                        {
                            tailL *= 0.96f;
                            tailR *= 0.96f;
                            out[i * kChannels] = tailL;
                            out[i * kChannels + 1] = tailR;
                        }
                    }
                    m_read.store(r + toRead, std::memory_order_release);
                    return;
                }
                // Playing a little faster or slower: linear interpolation between the neighbouring frames, `ratio` source frames
                // per frame out (the SDL path's SDL_SetAudioStreamFrequencyRatio).
                double ph = m_phase;
                size_t produced = 0;
                for (; produced < frameCount; ++produced)
                {
                    const size_t idx = static_cast<size_t>(ph);
                    if (idx + 1 >= avail)
                        break; // (ran dry: silence for the rest)
                    const float frac = static_cast<float>(ph - static_cast<double>(idx));
                    const size_t a = ((r + idx) & kRingMask) * kChannels;
                    const size_t b = ((r + idx + 1) & kRingMask) * kChannels;
                    out[produced * kChannels] = m_ring[a] + (m_ring[b] - m_ring[a]) * frac;
                    out[produced * kChannels + 1] = m_ring[a + 1] + (m_ring[b + 1] - m_ring[a + 1]) * frac;
                    ph += ratio;
                }
                if (produced < frameCount)
                {
                    float tailL = produced > 0 ? out[(produced - 1) * kChannels] : 0.0f;
                    float tailR = produced > 0 ? out[(produced - 1) * kChannels + 1] : 0.0f;
                    for (size_t i = produced; i < frameCount; ++i)
                    {
                        tailL *= 0.96f;
                        tailR *= 0.96f;
                        out[i * kChannels] = tailL;
                        out[i * kChannels + 1] = tailR;
                    }
                }
                const size_t consumed = std::min(static_cast<size_t>(ph), avail);
                m_phase = produced == frameCount ? ph - static_cast<double>(consumed) : 0.0;
                m_read.store(r + consumed, std::memory_order_release);
            }

            void closeStream()
            {
#if defined(HL_SEAM_AAUDIO) && defined(__ANDROID__)
                std::lock_guard<std::mutex> lk(m_streamMtx);
                if (m_stream != nullptr)
                {
                    AAudioStream_close(m_stream);
                    m_stream = nullptr;
                }
#endif
            }

#if defined(HL_SEAM_AAUDIO) && defined(__ANDROID__)
            // m_streamMtx held. The device's own rate and a normal buffer are asked for: the ring already holds the slack the
            // game's bursts need, so the stream stays in low-latency mode but is not asked for a tiny buffer.
            void openStreamLocked()
            {
                AAudioStreamBuilder *builder = nullptr;
                if (AAudio_createStreamBuilder(&builder) != AAUDIO_OK || builder == nullptr)
                {
                    __android_log_print(ANDROID_LOG_ERROR, "un5", "[aaudio] no stream builder");
                    return;
                }
                AAudioStreamBuilder_setDirection(builder, AAUDIO_DIRECTION_OUTPUT);
                AAudioStreamBuilder_setSampleRate(builder, static_cast<int32_t>(kSampleRate));
                AAudioStreamBuilder_setChannelCount(builder, static_cast<int32_t>(kChannels));
                AAudioStreamBuilder_setFormat(builder, AAUDIO_FORMAT_PCM_FLOAT);
                AAudioStreamBuilder_setPerformanceMode(builder, AAUDIO_PERFORMANCE_MODE_NONE);
                AAudioStreamBuilder_setSharingMode(builder, AAUDIO_SHARING_MODE_SHARED);
                AAudioStreamBuilder_setUsage(builder, AAUDIO_USAGE_GAME);
                AAudioStreamBuilder_setContentType(builder, AAUDIO_CONTENT_TYPE_MUSIC);
                AAudioStreamBuilder_setBufferCapacityInFrames(builder, 4096);
                AAudioStreamBuilder_setDataCallback(builder, &AAudioOutput::dataCallback, this);
                AAudioStreamBuilder_setErrorCallback(builder, &AAudioOutput::errorCallback, this);
                const aaudio_result_t result = AAudioStreamBuilder_openStream(builder, &m_stream);
                AAudioStreamBuilder_delete(builder);
                if (result != AAUDIO_OK || m_stream == nullptr)
                {
                    __android_log_print(ANDROID_LOG_ERROR, "un5", "[aaudio] openStream: %s", AAudio_convertResultToText(result));
                    m_stream = nullptr;
                    return;
                }
                if (!m_paused.load(std::memory_order_acquire))
                    AAudioStream_requestStart(m_stream);
            }

            static aaudio_data_callback_result_t dataCallback(AAudioStream *, void *userData, void *audioData, int32_t numFrames)
            {
                auto *self = static_cast<AAudioOutput *>(userData);
                if (numFrames > 0)
                    self->pullFrames(static_cast<float *>(audioData), static_cast<size_t>(numFrames));
                return AAUDIO_CALLBACK_RESULT_CONTINUE;
            }

            // The device went away (headphones out, Bluetooth gone, the audio server restarted): a new stream on the default
            // device. AAudio runs this on a thread of its own, and closing the stream from the callback itself is not allowed
            // on every Android version, so another thread does the reopening.
            static void errorCallback(AAudioStream *, void *userData, aaudio_result_t error)
            {
                auto *self = static_cast<AAudioOutput *>(userData);
                if (error != AAUDIO_ERROR_DISCONNECTED)
                    return;
                if (self->m_reopening.exchange(true))
                    return;
                std::thread([self] {
                    {
                        std::lock_guard<std::mutex> lk(self->m_streamMtx);
                        if (self->m_stream != nullptr)
                        {
                            AAudioStream_close(self->m_stream);
                            self->m_stream = nullptr;
                        }
                        self->openStreamLocked();
                    }
                    self->m_reopening.store(false);
                }).detach();
            }

            AAudioStream *m_stream = nullptr;
            std::mutex m_streamMtx;
            std::atomic<bool> m_reopening{false};
#endif

            std::array<float, kRingFrames * kChannels> m_ring{};
            std::atomic<size_t> m_read{0};
            std::atomic<size_t> m_write{0};
            std::atomic<bool> m_paused{false};
            std::atomic<bool> m_clearPending{false};
            std::atomic<float> m_ratio{1.0f};
            double m_phase = 0.0; // (the consumer's: the fraction of a frame already passed)
        };
    } // namespace

    std::unique_ptr<StreamOutput> makeAAudioOutput()
    {
        return std::make_unique<AAudioOutput>();
    }
} // namespace hl::audio
