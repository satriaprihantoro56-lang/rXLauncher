// Checks the ADX frame decoder of game/iop_native/cri_adxi.inc against ffmpeg's. See run_adx_test.sh.
#include <algorithm>
#include <cmath>
#include <cstdlib>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <iterator>
#include <fstream>
#include <vector>
static std::vector<int16_t> g_out;
extern "C" void hl_spu2_push_native_pcm(const int16_t *p, int frames, int) { g_out.insert(g_out.end(), p, p + frames * 2); }
#include "game/iop_native/cri_adxi.inc"

static std::vector<uint8_t> load(const char *n)
{
    std::ifstream f(n, std::ios::binary);
    return {std::istreambuf_iterator<char>(f), {}};
}

int main(int argc, char **argv)
{
    if (argc != 3)
        return 2;
    auto adx = load(argv[1]);
    const auto ref = load(argv[2]); // s16le stereo from ffmpeg
    const size_t start = ((size_t(adx[2]) << 8) | adx[3]) + 4u;
    const uint32_t channels = adx[7];
    const size_t samples = (size_t(adx[12]) << 24) | (size_t(adx[13]) << 16) | (size_t(adx[14]) << 8) | adx[15];
    const size_t bytes = (samples + 31) / 32 * 18 * channels;
    // CRI's decoder (and ours) uses scale+1; ffmpeg uses the stored value. Store one less so both agree.
    for (size_t o = start; o + 18 <= std::min(start + bytes, adx.size()); o += 18)
    {
        const unsigned s = ((adx[o] << 8) | adx[o + 1]) - 1u;
        adx[o] = uint8_t(s >> 8);
        adx[o + 1] = uint8_t(s);
    }
    hl_cri_adxi::decodeAndSubmit(adx.data() + start, static_cast<uint32_t>(std::min(bytes, adx.size() - start)), channels, 32767);
    const size_t n = std::min(std::min(g_out.size(), ref.size() / 2), samples * 2);
    int worst = 0;
    for (size_t i = 0; i < n; ++i)
    {
        int16_t r;
        std::memcpy(&r, ref.data() + i * 2, 2);
        worst = std::max(worst, std::abs(int(r) - g_out[i]));
    }
    std::printf("%zu samples compared, worst difference %d\n", n / 2, worst);
    return (n > 40000 && worst == 0) ? 0 : 1;
}
