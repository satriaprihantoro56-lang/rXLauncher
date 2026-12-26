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
        constexpr size_t kRingFrames = 32768;
        constexpr size_t kRingMask = kRingFrames - 1;
        constexpr size_t kRefillFrames = 2048;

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
                if (m_starved)
                {
                    if (avail < kRefillFrames)
                    {
                        std::memset(out, 0, frameCount * kChannels * sizeof(float));
                        return;
                    }
                    m_starved = false;
                }
                const double ratio = static_cast<double>(m_ratio.load(std::memory_order_relaxed));
                if (ratio == 1.0 && m_phase == 0.0)
                {
                    const size_t toRead = std::min(frameCount, avail);
                    for (size_t i = 0; i < toRead; ++i)
                    {
                        const size_t src = ((r + i) & kRingMask) * kChannels;
                        out[i * kChannels] = m_ring[src];
                        out[i * kChannels + 1] = m_ring[src + 1];
                    }
                    if (toRead < frameCount)
                    {
                        m_starved = true;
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
                double ph = m_phase;
                size_t produced = 0;
                for (; produced < frameCount; ++produced)
                {
                    const size_t idx = static_cast<size_t>(ph);
                    if (idx + 1 >= avail)
                        break;
                    const float frac = static_cast<float>(ph - static_cast<double>(idx));
                    const size_t a = ((r + idx) & kRingMask) * kChannels;
                    const size_t b = ((r + idx + 1) & kRingMask) * kChannels;
                    out[produced * kChannels] = m_ring[a] + (m_ring[b] - m_ring[a]) * frac;
                    out[produced * kChannels + 1] = m_ring[a + 1] + (m_ring[b + 1] - m_ring[a + 1]) * frac;
                    ph += ratio;
                }
                if (produced < frameCount)
                {
                    m_starved = true;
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
            void openStreamLocked()
            {
                AAudioStreamBuilder *builder = nullptr;
                if (AAudio_createStreamBuilder(&builder) != AAUDIO_OK || builder == nullptr)
                {
                    __android_log_print(ANDROID_LOG_ERROR, "nsun5", "[aaudio] no stream builder");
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
                    __android_log_print(ANDROID_LOG_ERROR, "nsun5", "[aaudio] openStream: %s", AAudio_convertResultToText(result));
                    m_stream = nullptr;
                    return;
                }
                AAudioStream_setBufferSizeInFrames(m_stream, AAudioStream_getFramesPerBurst(m_stream) * 4);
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
            double m_phase = 0.0;
            bool m_starved = false;
        };
    }

    std::unique_ptr<StreamOutput> makeAAudioOutput()
    {
        return std::make_unique<AAudioOutput>();
    }
}
