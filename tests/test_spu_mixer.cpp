#include "audio/spu_mixer.h"

#include <cmath>
#include <cstdio>
#include <cstring>
#include <vector>

using namespace hl::audio;

static int g_fail = 0;
static void expect(bool ok, const char *what)
{
    if (!ok) { std::fprintf(stderr, "FAIL: %s\n", what); ++g_fail; }
}

// Same plain encoder as test_spu_adpcm (best predictor/shift per block).
static void encodeBlock(const int16_t *in, AdpcmState &st, uint8_t *block, uint8_t flags)
{
    static const int f0[5] = {0, 60, 115, 98, 122}, f1[5] = {0, 0, -52, -55, -60};
    double best = 1e30; uint8_t bb[16] = {}; AdpcmState bs = st;
    for (int p = 0; p < 5; ++p)
        for (int sh = 0; sh <= 12; ++sh)
        {
            AdpcmState s = st; uint8_t b[16] = {}; b[0] = uint8_t((p << 4) | sh); b[1] = flags; double err = 0;
            for (int i = 0; i < 28; ++i)
            {
                const int pred = (f0[p] * s.hist1 + f1[p] * s.hist2 + 32) >> 6;
                int q = int(std::lround(double(in[i] - pred) * (1 << sh) / 4096.0)); q = q < -8 ? -8 : (q > 7 ? 7 : q);
                int dec = ((int16_t)((q & 0xF) << 12) >> sh) + pred; dec = dec < -32768 ? -32768 : (dec > 32767 ? 32767 : dec);
                err += double(dec - in[i]) * (dec - in[i]); s.hist2 = s.hist1; s.hist1 = dec;
                b[2 + i / 2] |= (i & 1) ? uint8_t((q & 0xF) << 4) : uint8_t(q & 0xF);
            }
            if (err < best) { best = err; std::memcpy(bb, b, 16); bs = s; }
        }
    std::memcpy(block, bb, 16); st = bs;
}

// A sine of `blocks` blocks at `addr`; flags per last block. Returns the PCM it encodes.
static std::vector<int16_t> putSine(SpuMixer &m, uint32_t addr, int blocks, uint8_t lastFlags, bool loopStartFirst, double cycles = 8)
{
    std::vector<int16_t> pcm(28 * blocks);
    for (size_t i = 0; i < pcm.size(); ++i) pcm[i] = int16_t(12000 * std::sin(2.0 * M_PI * cycles * i / pcm.size()));
    AdpcmState es;
    for (int b = 0; b < blocks; ++b)
    {
        uint8_t fl = 0;
        if (b == 0 && loopStartFirst) fl |= kAdpcmLoopStart;
        if (b == blocks - 1) fl |= lastFlags;
        encodeBlock(&pcm[28 * b], es, &m.ram()[addr + 16 * b], fl);
    }
    return pcm;
}

// Fastest attack, slowest decay (field 15), sustain level max, sustain frozen: full volume right away and it stays.
// (A fast decay would dip the level first: the decay phase always takes at least one tick before it sees its target.)
static void openEnvelope(Voice &v)
{
    v.adsr1 = 0x00FF;                 // attack rate 0, decay field 15, sustain level 15
    v.adsr2 = (0x7Fu << 6) | 0x0000u; // sustain rate 0x7F = frozen, decreasing; release rate 0
}

int main()
{
    {   // envelope: attack reaches the top fast, decay settles at the sustain level, sustain holds, release goes to 0
        SpuMixer m(1); Voice &v = m.voice(0);
        v.adsr1 = (0u << 8) | (0u << 4) | 0x7u; // attack fastest, decay shift 0 (fast), sustain level 7 -> 0x4000
        v.adsr2 = (0x7Fu << 6) | 0x0Au;         // sustain frozen, release rate 10 (shift 40: effectively slow)
        m.ram()[1] = kAdpcmEnd | kAdpcmLoop;    // a looping silent block: the voice stays active
        m.keyOn(0);
        int peak = 0; std::vector<float> out(2);
        for (int i = 0; i < 12; ++i) { out[0] = out[1] = 0; m.mix(out.data(), 1); if (v.level > peak) peak = v.level; }
        expect(peak == 0x7FFF, "attack reaches 0x7FFF");
        for (int i = 0; i < 2000; ++i) m.mix(out.data(), 1);
        expect(v.phase == EnvPhase::Sustain, "decay hands over to sustain");
        expect(v.level <= 0x4000 && v.level > 0x4000 - 8 * 4, "decay stops at the sustain level (0x4000)");
        const int held = v.level;
        for (int i = 0; i < 5000; ++i) m.mix(out.data(), 1);
        expect(v.level == held, "frozen sustain holds the level");
        v.adsr2 = (0x7Fu << 6); // release rate 0: fastest
        m.keyOff(0);
        for (int i = 0; i < 100; ++i) m.mix(out.data(), 1);
        expect(!v.active && v.level == 0, "release reaches 0 and frees the voice");
    }
    {   // exponential decay is geometric: each step smaller than the last
        SpuMixer m(1); Voice &v = m.voice(0);
        v.adsr1 = 0x0000 | (2u << 4); // decay shift field 2 (x4 = 8), sustain level 0 -> 0x800
        v.adsr2 = 0x7Fu << 6;
        m.ram()[1] = kAdpcmEnd | kAdpcmLoop;
        m.keyOn(0);
        std::vector<float> out(2);
        for (int i = 0; i < 6; ++i) m.mix(out.data(), 1);
        int prev = v.level, prevDrop = 1 << 30; bool geometric = true, decreasing = true; int samples = 0;
        while (v.phase == EnvPhase::Decay && samples++ < 200000)
        {
            m.mix(out.data(), 1);
            const int drop = prev - v.level;
            if (drop < 0) decreasing = false;
            if (drop > 0) { if (drop > prevDrop + 1) geometric = false; prevDrop = drop; }
            prev = v.level;
        }
        expect(decreasing, "decay never rises");
        expect(geometric, "exponential decay steps do not grow");
        expect(v.level <= 0x800, "decay reached the sustain level 0x800");
    }
    {   // playback: a sine at pitch 0x1000 comes out as the decoded samples (full volume, unity)
        SpuMixer m(1); Voice &v = m.voice(0);
        const auto pcm = putSine(m, 0x1000, 20, kAdpcmEnd, false);
        v.startAddr = 0x1000; v.pitch = 0x1000; openEnvelope(v);
        m.keyOn(0);
        std::vector<float> out(2 * 28 * 19, 0.0f);
        m.mix(out.data(), 28 * 19);
        double sig = 0, err = 0; size_t n = 0;
        for (size_t i = 40; i < 28 * 18; ++i)
        {   // skip the attack
            const double want = pcm[i] / 32768.0, got = out[2 * i];
            sig += want * want; err += (got - want) * (got - want); ++n;
        }
        const double snr = 10 * std::log10(sig / (err + 1e-12));
        std::printf("playback vs source SNR %.1f dB over %zu samples\n", snr, n);
        expect(snr > 25.0, "unity-pitch playback matches the source");
        expect(std::fabs(out[2 * 100] - out[2 * 100 + 1]) < 1e-6f, "equal volumes give equal channels");
    }
    {   // pitch: 0x2000 plays twice as fast, so a source of 1120 samples is over after 700 frames at 2x but not at 1x
        SpuMixer a(1), b(1);
        putSine(a, 0, 40, kAdpcmEnd, false); putSine(b, 0, 40, kAdpcmEnd, false);
        a.voice(0).pitch = 0x1000; b.voice(0).pitch = 0x2000; openEnvelope(a.voice(0)); openEnvelope(b.voice(0));
        a.keyOn(0); b.keyOn(0);
        std::vector<float> out(2 * 700, 0.0f), out2(2 * 700, 0.0f);
        a.mix(out.data(), 700); b.mix(out2.data(), 700);
        expect(b.voice(0).endx && !b.voice(0).active, "double pitch: over after 700 frames");
        expect(a.voice(0).active && !a.voice(0).endx, "single pitch: still playing after 700 frames");
        double late = 0; for (int i = 650; i < 700; ++i) late += std::fabs(out2[2 * i]);
        expect(late == 0.0, "a stopped voice is silent");
        a.voice(0).active = false; a.voice(0).pitch = 0x800; a.keyOn(0);
        std::vector<float> o3(2 * 1500, 0.0f); a.mix(o3.data(), 1500);
        expect(a.voice(0).active, "half pitch: 1120 samples last 2240 frames");
    }
    {   // loop: a looping sample keeps sounding long after its length; a non-looping one falls silent
        SpuMixer m(2);
        putSine(m, 0, 4, kAdpcmEnd | kAdpcmLoop, true);          // loops (loop start on block 0)
        putSine(m, 0x400, 4, kAdpcmEnd, false);                  // plays once
        for (int i = 0; i < 2; ++i) { m.voice(i).startAddr = i ? 0x400 : 0; openEnvelope(m.voice(i)); m.keyOn(i); }
        std::vector<float> o(2 * 2000, 0.0f);
        m.mix(o.data(), 2000);
        expect(m.voice(0).active, "looping voice is still playing");
        expect(!m.voice(1).active, "one-shot voice stopped at its end");
        double tail = 0; for (int i = 1500; i < 2000; ++i) tail += std::fabs(o[2 * i]);
        expect(tail > 10.0, "the loop keeps producing sound");
    }
    {   // volume, pan and master
        SpuMixer m(1);
        putSine(m, 0, 4, kAdpcmEnd | kAdpcmLoop, true);
        Voice &v = m.voice(0); openEnvelope(v); v.volL = 0x3FFF; v.volR = 0;
        m.keyOn(0);
        std::vector<float> o(2 * 200, 0.0f); m.mix(o.data(), 200);
        double l = 0, r = 0; for (int i = 50; i < 200; ++i) { l += std::fabs(o[2 * i]); r += std::fabs(o[2 * i + 1]); }
        expect(l > 1.0 && r == 0.0, "left-only pan");
        m.keyOn(0); m.setMasterVolume(0.5f);
        std::vector<float> o2(2 * 200, 0.0f); m.mix(o2.data(), 200);
        double l2 = 0; for (int i = 50; i < 200; ++i) l2 += std::fabs(o2[2 * i]);
        expect(std::fabs(l2 / l - 0.5) < 0.05, "master volume halves the level");
    }
    {   // two loud voices sum and clamp at the rails
        SpuMixer m(2);
        std::vector<int16_t> loud(28 * 4, 30000);
        AdpcmState es; for (int b = 0; b < 4; ++b) encodeBlock(&loud[28 * b], es, &m.ram()[16 * b], b == 3 ? (kAdpcmEnd | kAdpcmLoop) : (b == 0 ? kAdpcmLoopStart : 0));
        for (int i = 0; i < 2; ++i) { openEnvelope(m.voice(i)); m.keyOn(i); }
        std::vector<float> o(2 * 300, 0.0f); m.mix(o.data(), 300);
        bool inRange = true; for (float x : o) inRange = inRange && x >= -1.0f && x <= 1.0f;
        expect(inRange && o[2 * 250] == 1.0f, "sum clamps at +1.0");
    }
    if (g_fail == 0) std::puts("test_spu_mixer: OK");
    return g_fail == 0 ? 0 : 1;
}
