#include "audio/spu_mixer.h"

#include <algorithm>

namespace hl::audio
{
    namespace
    {
        // One envelope tick from a 7-bit rate (shift<<2 | step bits). Returns the new level.
        void tick(Voice &v, uint32_t rate, bool decrease, bool exponential, int32_t target)
        {
            const int shift = static_cast<int>(rate >> 2);
            int32_t step = decrease ? -8 + static_cast<int32_t>(rate & 3u) : 7 - static_cast<int32_t>(rate & 3u);
            int32_t inc = 0x8000 >> std::max(0, shift - 11);
            step <<= std::max(0, 11 - shift);
            if (exponential)
            {
                if (decrease)
                    step = (step * v.level) >> 15;
                else if (v.level > 0x6000)
                    inc >>= 2;
            }
            v.envCounter += static_cast<uint32_t>(inc);
            if (v.envCounter & 0x8000u)
            {
                v.envCounter = 0;
                v.level = std::clamp(v.level + step, 0, 0x7FFF);
            }
            (void)target;
        }
    } // namespace

    SpuMixer::SpuMixer(size_t voices) : m_ram(kSpuRamBytes, 0), m_voices(voices) {}

    void SpuMixer::keyOn(size_t i)
    {
        Voice &v = m_voices[i];
        v.adpcm = AdpcmState{};
        v.nax = v.startAddr & (kSpuRamBytes - 1u) & ~15u;
        v.loopAddr = v.nax;
        v.streamEnded = false;
        v.endx = false;
        v.base = 0;
        v.pos12 = 0;
        v.window.clear();
        v.level = 0;
        v.envCounter = 0;
        v.phase = EnvPhase::Attack;
        v.active = true;
    }

    void SpuMixer::keyOff(size_t i)
    {
        Voice &v = m_voices[i];
        if (v.active)
        {
            v.phase = EnvPhase::Release;
            v.envCounter = 0;
        }
    }

    void SpuMixer::stepEnvelope(Voice &v)
    {
        switch (v.phase)
        {
        case EnvPhase::Attack:
            tick(v, (v.adsr1 >> 8) & 0x7Fu, false, (v.adsr1 >> 15) & 1u, 0x7FFF);
            if (v.level >= 0x7FFF)
            {
                v.phase = EnvPhase::Decay;
                v.envCounter = 0;
            }
            break;
        case EnvPhase::Decay:
        {
            const int32_t sustainLevel = ((v.adsr1 & 0xFu) + 1) * 0x800;
            tick(v, ((v.adsr1 >> 4) & 0xFu) << 2, true, true, sustainLevel);
            if (v.level <= sustainLevel)
            {
                v.phase = EnvPhase::Sustain;
                v.envCounter = 0;
            }
            break;
        }
        case EnvPhase::Sustain:
            // ADSR2 bits 12..6 are the 7-bit rate (shift<<2 | step); bit 14 decrease, bit 15 exponential
            tick(v, (v.adsr2 >> 6) & 0x7Fu, (v.adsr2 >> 14) & 1u, (v.adsr2 >> 15) & 1u, 0x7FFF);
            break;
        case EnvPhase::Release:
            tick(v, (v.adsr2 & 0x1Fu) << 2, true, (v.adsr2 >> 5) & 1u, 0);
            if (v.level <= 0)
            {
                v.phase = EnvPhase::Off;
                v.active = false;
            }
            break;
        case EnvPhase::Off:
            break;
        }
    }

    void SpuMixer::decodeNext(Voice &v)
    {
        const uint8_t *block = &m_ram[v.nax];
        int16_t out[kAdpcmBlockSamples];
        const uint8_t flags = adpcmDecodeBlock(block, v.adpcm, out);
        v.window.insert(v.window.end(), out, out + kAdpcmBlockSamples);
        if (flags & kAdpcmLoopStart)
            v.loopAddr = v.nax;
        if (flags & kAdpcmEnd)
        {
            v.endx = true;
            if (flags & kAdpcmLoop)
                v.nax = v.loopAddr;
            else
                v.streamEnded = true;
        }
        else
        {
            v.nax = (v.nax + kAdpcmBlockBytes) & (kSpuRamBytes - 1u);
        }
    }

    float SpuMixer::renderVoice(Voice &v, float &left, float &right)
    {
        const uint64_t idx = v.pos12 >> 12;
        const int32_t frac = static_cast<int32_t>(v.pos12 & 0xFFFu);
        while (v.base + v.window.size() <= idx + 1 && !v.streamEnded)
            decodeNext(v);
        if (idx >= v.base + v.window.size())
        {   // past the last decoded sample of a stream that ended without a loop: the voice stops
            v.active = false;
            v.phase = EnvPhase::Off;
            v.level = 0;
            return 0.0f;
        }
        const int32_t s0 = v.window[idx - v.base];
        const int32_t s1 = (idx + 1 < v.base + v.window.size()) ? v.window[idx + 1 - v.base] : 0;
        const float sample = static_cast<float>(s0 + (((s1 - s0) * frac) >> 12)) * (1.0f / 32768.0f);

        v.pos12 += std::min<uint32_t>(v.pitch, 0x3FFFu);
        if (idx - v.base > 96)
        {   // drop what is behind the playhead
            const size_t drop = static_cast<size_t>(idx - v.base - 32);
            v.window.erase(v.window.begin(), v.window.begin() + static_cast<std::ptrdiff_t>(drop));
            v.base += drop;
        }

        const float env = static_cast<float>(v.level) * (1.0f / 32767.0f);
        auto vol = [](uint16_t raw) {
            if (raw & 0x8000u)
                return 0.0f; // sweep: not supported
            const int32_t s = static_cast<int16_t>(static_cast<uint16_t>(raw << 1)) >> 1; // 15-bit signed
            return static_cast<float>(s) * (1.0f / 16384.0f);
        };
        left = sample * env * vol(v.volL);
        right = sample * env * vol(v.volR);
        return sample;
    }

    void SpuMixer::mix(float *out, size_t frames)
    {
        for (size_t f = 0; f < frames; ++f)
        {
            float l = 0.0f, r = 0.0f;
            for (Voice &v : m_voices)
            {
                if (!v.active)
                    continue;
                float vl = 0.0f, vr = 0.0f;
                renderVoice(v, vl, vr);
                l += vl;
                r += vr;
                if (v.active)
                    stepEnvelope(v);
            }
            out[2 * f] = std::clamp(out[2 * f] + l * m_master, -1.0f, 1.0f);
            out[2 * f + 1] = std::clamp(out[2 * f + 1] + r * m_master, -1.0f, 1.0f);
        }
    }
} // namespace hl::audio
