#pragma once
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
        uint16_t volL = 0x3FFF, volR = 0x3FFF;
        uint16_t pitch = 0x1000;
        uint32_t startAddr = 0;
        uint16_t adsr1 = 0, adsr2 = 0;

        bool active = false;
        bool endx = false;
        EnvPhase phase = EnvPhase::Off;
        int32_t level = 0;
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
        void mix(float *out, size_t frames);

    private:
        float renderVoice(Voice &v, float &left, float &right);
        void decodeNext(Voice &v);
        static void stepEnvelope(Voice &v);

        std::vector<uint8_t> m_ram;
        std::vector<Voice> m_voices;
        float m_master = 1.0f;
    };
}
