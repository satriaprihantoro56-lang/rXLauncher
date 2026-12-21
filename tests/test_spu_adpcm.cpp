#include "audio/spu_adpcm.h"

#include <cmath>
#include <cstdio>
#include <vector>

using namespace hl::audio;

static int g_fail = 0;
static void expect(bool ok, const char *what)
{
    if (!ok) { std::fprintf(stderr, "FAIL: %s\n", what); ++g_fail; }
}

// A plain encoder for the round trip: picks the best predictor/shift per block by trying all of them.
static void encodeBlock(const int16_t *in, AdpcmState &st, uint8_t *block, uint8_t flags)
{
    static const int f0[5] = {0, 60, 115, 98, 122}, f1[5] = {0, 0, -52, -55, -60};
    double best = 1e30;
    uint8_t bestBlock[16] = {};
    AdpcmState bestSt = st;
    for (int p = 0; p < 5; ++p)
        for (int sh = 0; sh <= 12; ++sh)
        {
            AdpcmState s = st;
            uint8_t b[16] = {};
            b[0] = static_cast<uint8_t>((p << 4) | sh);
            b[1] = flags;
            double err = 0;
            for (int i = 0; i < 28; ++i)
            {
                const int pred = (f0[p] * s.hist1 + f1[p] * s.hist2 + 32) >> 6;
                int q = static_cast<int>(std::lround(static_cast<double>(in[i] - pred) * (1 << sh) / 4096.0));
                q = q < -8 ? -8 : (q > 7 ? 7 : q);
                const int dec = ((static_cast<int16_t>((q & 0xF) << 12)) >> sh) + pred;
                const int clamped = dec < -32768 ? -32768 : (dec > 32767 ? 32767 : dec);
                err += static_cast<double>(clamped - in[i]) * (clamped - in[i]);
                s.hist2 = s.hist1;
                s.hist1 = clamped;
                b[2 + i / 2] |= (i & 1) ? static_cast<uint8_t>((q & 0xF) << 4) : static_cast<uint8_t>(q & 0xF);
            }
            if (err < best) { best = err; for (int i = 0; i < 16; ++i) bestBlock[i] = b[i]; bestSt = s; }
        }
    for (int i = 0; i < 16; ++i) block[i] = bestBlock[i];
    st = bestSt;
}

int main()
{
    {   // hand vector: predictor 0, shift 12 -> sample = nibble sign-extended
        uint8_t b[16] = {0x0C, 0x00};
        b[2] = 0x21; // samples 1 then 2
        b[3] = 0xF8; // -1... low nibble 8 = -8, high nibble F = -1
        AdpcmState st; int16_t out[28];
        adpcmDecodeBlock(b, st, out);
        expect(out[0] == 1 && out[1] == 2, "nibbles 1,2 at shift 12");
        expect(out[2] == -8 && out[3] == -1, "nibbles 8,F are -8,-1");
        expect(out[4] == 0, "zero nibble is 0");
    }
    {   // hand vector: predictor 1 (60/64) feeds back the previous sample
        uint8_t b[16] = {0x1C, 0x00};
        b[2] = 0x01; // sample0 = 1, sample1 = 0 + predicted
        AdpcmState st; st.hist1 = 6400; // 60*6400/64 = 6000 (+32>>6 rounding)
        int16_t out[28];
        adpcmDecodeBlock(b, st, out);
        expect(out[0] == 1 + 6000, "predictor 1 uses hist1*60/64");
        expect(out[1] == (60 * out[0] + 32) / 64 || out[1] == ((60 * out[0] + 32) >> 6), "second sample follows the filter");
    }
    {   // clamping at the rails
        uint8_t b[16] = {0x4C, 0x00};
        b[2] = 0x77; // large positive, predictor 4 (122/64)
        AdpcmState st; st.hist1 = 32000; st.hist2 = -32000;
        int16_t out[28];
        adpcmDecodeBlock(b, st, out);
        bool inRange = true;
        for (int i = 0; i < 28; ++i) inRange = inRange && out[i] >= -32768 && out[i] <= 32767;
        expect(inRange, "output stays in int16");
        expect(out[0] == 32767, "positive overflow clamps to 32767");
    }
    {   // flags and end handling
        std::vector<uint8_t> data(16 * 4, 0);
        data[16 * 2 + 1] = kAdpcmEnd | kAdpcmLoop;
        AdpcmState st; std::vector<int16_t> out(28 * 4); uint8_t fl = 0;
        const size_t n = adpcmDecode(data.data(), 4, st, out.data(), &fl);
        expect(n == 28 * 3, "stops after the end block");
        expect((fl & kAdpcmEnd) && (fl & kAdpcmLoop), "returns the end block's flags");
    }
    {   // round trip: a sine through the encoder and back stays close
        const int blocks = 40;
        std::vector<int16_t> pcm(28 * blocks);
        for (size_t i = 0; i < pcm.size(); ++i)
            pcm[i] = static_cast<int16_t>(12000 * std::sin(2.0 * M_PI * 440.0 * i / 48000.0));
        std::vector<uint8_t> enc(16 * blocks);
        AdpcmState es;
        for (int b = 0; b < blocks; ++b)
            encodeBlock(&pcm[28 * b], es, &enc[16 * b], b == blocks - 1 ? kAdpcmEnd : 0);
        AdpcmState ds; std::vector<int16_t> dec(28 * blocks); uint8_t fl;
        const size_t n = adpcmDecode(enc.data(), blocks, ds, dec.data(), &fl);
        expect(n == pcm.size(), "round trip length");
        double sig = 0, err = 0;
        for (size_t i = 0; i < n; ++i) { sig += double(pcm[i]) * pcm[i]; err += double(dec[i] - pcm[i]) * (dec[i] - pcm[i]); }
        const double snr = 10.0 * std::log10(sig / (err + 1e-9));
        std::printf("round trip SNR %.1f dB\n", snr);
        expect(snr > 30.0, "round trip SNR above 30 dB");
        expect(es.hist1 == ds.hist1 && es.hist2 == ds.hist2, "encoder and decoder agree on state");
    }
    if (g_fail == 0) std::puts("test_spu_adpcm: OK");
    return g_fail == 0 ? 0 : 1;
}
