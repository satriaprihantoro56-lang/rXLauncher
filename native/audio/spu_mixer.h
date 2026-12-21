#pragma once
// SPU2 voices and the 48 kHz mixer (tahap 2): ADPCM stream from SPU RAM, pitch, loop/end flags, ADSR, volume, sum.
//
// Simplifications, all to be checked against ARMSX2's SPU2 with a golden dump before this replaces it:
//  - linear interpolation between samples (the SPU2 uses a 4-point Gauss table),
//  - fixed volume only (the sweep modes, bit 15 of the volume registers, read as 0),
//  - no reverb, no noise, no FM, no external input, no core 0/1 split (one bank of N voices).
// ADSR follows the well-known SPU envelope model (rate = shift<<2 | step, counter at 0x8000, exponential
// modes), the same one DuckStation and Mednafen implement. Decay and release have no step bits: their 7-bit rate is
// (field << 2), i.e. the field is the shift.
#include <cstddef>
#include <cstdint>
#include <vector>

#include "audio/spu_adpcm.h"

namespace hl::audio
{
    constexpr size_t kSpuRamBytes = 2u * 1024u * 1024u;

    enum class EnvPhase : uint8_t { Off, Attack, Decay, Sustain, Release };

    struct Voice
    {
        // registers (as the game writes them)
        uint16_t volL = 0x3FFF, volR = 0x3FFF; // bit 15 clear: fixed, signed 15 bit, 0x3FFF ~ +1.0 (sweep unsupported)
        uint16_t pitch = 0x1000;               // 4.12: 0x1000 = 48 kHz source rate
        uint32_t startAddr = 0;                // byte address in SPU RAM
        uint16_t adsr1 = 0, adsr2 = 0;

        // state
        bool active = false;
        bool endx = false; // the stream reached an end-flag block
        EnvPhase phase = EnvPhase::Off;
        int32_t level = 0; // 0..0x7FFF
        uint32_t envCounter = 0;

    private:
        friend class SpuMixer;
        AdpcmState adpcm;
        uint32_t nax = 0, loopAddr = 0;
        bool streamEnded = false;
        uint64_t base = 0, pos12 = 0;
        std::vector<int16_t> window;
    };

    class SpuMixer
    {
    public:
        explicit SpuMixer(size_t voices = 48);

        std::vector<uint8_t> &ram() { return m_ram; }
        Voice &voice(size_t i) { return m_voices[i]; }
        size_t voiceCount() const { return m_voices.size(); }
        void setMasterVolume(float v) { m_master = v; }

        void keyOn(size_t i);
        void keyOff(size_t i);
        // Adds `frames` stereo frames (interleaved float, -1..1) into `out` (it does not clear it) and clamps.
        void mix(float *out, size_t frames);

    private:
        float renderVoice(Voice &v, float &left, float &right);
        void decodeNext(Voice &v);
        static void stepEnvelope(Voice &v);

        std::vector<uint8_t> m_ram;
        std::vector<Voice> m_voices;
        float m_master = 1.0f;
    };
} // namespace hl::audio
