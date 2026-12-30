
extern "C" void hl_spu2_push_native_pcm(const int16_t *interleavedStereo, int frames, int volumeQ15);
// v1.77 IOP Streaming Native (I5): CRI_ADXI (SID 0x90000200) ADPCM decoder & RPC state.
// Included from game/iop_native/iop_audio.inc.
// Active fno confirmed on TECNO LI7: 0x2, 0x400, 0x403, 0x408, 0x40a, 0x40c (48000 Hz), 0x422.
namespace hl_cri_adxi
{
    struct AdxChannel
    {
        int32_t s1 = 0;
        int32_t s2 = 0;
    };

    struct AdxStreamState
    {
        uint32_t sampleRate = 48000u;
        uint32_t channels = 2u;
        uint32_t highpassCutoff = 500u;
        int32_t coef1 = 0;
        int32_t coef2 = 0;
        bool initialized = false;
        bool playing = false;
        AdxChannel ch[2]{};
        uint64_t decodedSamples = 0u;
    };

    AdxStreamState g_state{};
    uint64_t g_fnoCounts[8]{};

    // Standard CRI ADX predictor coefficient calculation (Q12 fixed-point).
    inline void computeCoefs(uint32_t cutoffHz, uint32_t sampleRate, int32_t &outCoef1, int32_t &outCoef2)
    {
        if (sampleRate == 0u)
            sampleRate = 48000u;
        const double z = std::cos(2.0 * 3.14159265358979323846 * static_cast<double>(cutoffHz) / static_cast<double>(sampleRate));
        const double a = std::sqrt(2.0) - z;
        const double b = std::sqrt(2.0) - 1.0;
        const double c = (a - std::sqrt((a + b) * (a - b))) / b;
        outCoef1 = static_cast<int32_t>(std::lround(c * 8192.0));
        outCoef2 = static_cast<int32_t>(std::lround(-(c * c) * 4096.0));
    }

    inline int16_t clamp16(int32_t v)
    {
        if (v > 32767) return 32767;
        if (v < -32768) return -32768;
        return static_cast<int16_t>(v);
    }

    // Decodes one 18-byte CRI ADX ADPCM frame into 32 signed 16-bit PCM samples.
    inline void decodeFrame(const uint8_t frame[18], AdxChannel &ch, int32_t coef1, int32_t coef2, int16_t outPcm[32])
    {
        const uint16_t scaleRaw = static_cast<uint16_t>((static_cast<uint16_t>(frame[0]) << 8) | frame[1]);
        const int32_t scale = static_cast<int32_t>(scaleRaw & 0x1FFFu) + 1;
        int32_t s1 = ch.s1;
        int32_t s2 = ch.s2;
        int outIdx = 0;
        for (int i = 2; i < 18; ++i)
        {
            const uint8_t byte = frame[i];
            int32_t nibbles[2] = {
                static_cast<int32_t>(byte >> 4),
                static_cast<int32_t>(byte & 0x0Fu),
            };
            for (int n = 0; n < 2; ++n)
            {
                if (nibbles[n] >= 8)
                    nibbles[n] -= 16;
                const int32_t pred = (coef1 * s1 + coef2 * s2) >> 12;
                const int32_t sample = static_cast<int32_t>(clamp16(nibbles[n] * scale + pred));
                s2 = s1;
                s1 = sample;
                outPcm[outIdx++] = static_cast<int16_t>(sample);
            }
        }
        ch.s1 = s1;
        ch.s2 = s2;
    }

    inline void initIfNeeded()
    {
        if (!g_state.initialized)
        {
            computeCoefs(g_state.highpassCutoff, g_state.sampleRate, g_state.coef1, g_state.coef2);
            g_state.initialized = true;
        }
    }

    inline void onRpc(uint8_t *rdram, uint32_t fno, uint32_t sendBuf)
    {
        initIfNeeded();
        switch (fno)
        {
        case 0x002u: ++g_fnoCounts[0]; g_state.playing = false; break;
        case 0x400u: ++g_fnoCounts[1]; break;
        case 0x403u: ++g_fnoCounts[2]; break;
        case 0x408u: ++g_fnoCounts[3]; g_state.playing = true; break;
        case 0x40au: ++g_fnoCounts[4]; g_state.playing = false; g_state.ch[0] = {}; g_state.ch[1] = {}; break;
        case 0x40cu:
            ++g_fnoCounts[5];
            if (rdram != nullptr && sendBuf != 0u && (sendBuf & 0x1FFFFFFu) + 4u <= 0x2000000u)
            {
                uint32_t sr = 0u;
                std::memcpy(&sr, rdram + (sendBuf & 0x1FFFFFFu), sizeof(sr));
                if (sr >= 8000u && sr <= 96000u)
                {
                    g_state.sampleRate = sr;
                    computeCoefs(g_state.highpassCutoff, g_state.sampleRate, g_state.coef1, g_state.coef2);
                }
            }
            break;
        case 0x422u: ++g_fnoCounts[6]; break;
        default:     ++g_fnoCounts[7]; break;
        }
    }

    // Decodes a chunk of 18-byte CRI ADX ADPCM blocks (mono or stereo interleaved)
    // and submits 16-bit stereo PCM straight to the native AAudio/SPU2 output path.
    inline uint32_t decodeAndSubmit(const uint8_t *adxData, uint32_t bytes, uint32_t channels, int32_t masterVolQ15)
    {
        if (adxData == nullptr || bytes < 18u)
            return 0u;
        initIfNeeded();
        const uint32_t chCount = (channels == 1u) ? 1u : 2u;
        const uint32_t stride = 18u * chCount;
        uint32_t totalFrames = 0u;
        int16_t pcmL[32]{};
        int16_t pcmR[32]{};
        int16_t stereo[64]{};
        for (uint32_t off = 0u; off + stride <= bytes; off += stride)
        {
            decodeFrame(adxData + off, g_state.ch[0], g_state.coef1, g_state.coef2, pcmL);
            if (chCount == 2u)
                decodeFrame(adxData + off + 18u, g_state.ch[1], g_state.coef1, g_state.coef2, pcmR);
            for (int i = 0; i < 32; ++i)
            {
                stereo[i * 2] = pcmL[i];
                stereo[i * 2 + 1] = (chCount == 2u) ? pcmR[i] : pcmL[i];
            }
            hl_spu2_push_native_pcm(stereo, 32, masterVolQ15);
            totalFrames += 32u;
        }
        g_state.decodedSamples += totalFrames;
        return totalFrames;
    }
}
