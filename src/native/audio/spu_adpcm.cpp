#include "audio/spu_adpcm.h"

#include <algorithm>

namespace hl::audio
{
    namespace
    {
        constexpr int32_t kF0[5] = {0, 60, 115, 98, 122};
        constexpr int32_t kF1[5] = {0, 0, -52, -55, -60};
    } // namespace

    uint8_t adpcmDecodeBlock(const uint8_t *block, AdpcmState &st, int16_t *out)
    {
        const uint32_t shift = std::min<uint32_t>(block[0] & 0x0Fu, 12u);
        const uint32_t pred = std::min<uint32_t>((block[0] >> 4) & 0x0Fu, 4u);
        const uint8_t flags = block[1];
        for (size_t i = 0; i < kAdpcmBlockSamples; ++i)
        {
            const uint8_t byte = block[2 + i / 2];
            const uint32_t nib = (i & 1u) ? (byte >> 4) : (byte & 0x0Fu);
            // sign-extend the nibble into the top of an int16, then arithmetic shift down by `shift`
            int32_t s = static_cast<int16_t>(static_cast<uint16_t>(nib << 12)) >> shift;
            s += (kF0[pred] * st.hist1 + kF1[pred] * st.hist2 + 32) >> 6;
            s = std::clamp(s, -32768, 32767);
            st.hist2 = st.hist1;
            st.hist1 = s;
            out[i] = static_cast<int16_t>(s);
        }
        return flags;
    }

    size_t adpcmDecode(const uint8_t *data, size_t blocks, AdpcmState &st, int16_t *out, uint8_t *endFlags)
    {
        size_t written = 0;
        uint8_t flags = 0;
        for (size_t b = 0; b < blocks; ++b)
        {
            flags = adpcmDecodeBlock(data + b * kAdpcmBlockBytes, st, out + written);
            written += kAdpcmBlockSamples;
            if (flags & kAdpcmEnd)
                break;
        }
        if (endFlags)
            *endFlags = flags;
        return written;
    }
} // namespace hl::audio
