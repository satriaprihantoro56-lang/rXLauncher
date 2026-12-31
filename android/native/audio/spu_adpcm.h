#pragma once
#include <cstddef>
#include <cstdint>

namespace hl::audio
{
    constexpr size_t kAdpcmBlockBytes = 16;
    constexpr size_t kAdpcmBlockSamples = 28;

    enum AdpcmFlag : uint8_t { kAdpcmEnd = 1, kAdpcmLoop = 2, kAdpcmLoopStart = 4 };

    struct AdpcmState
    {
        int32_t hist1 = 0, hist2 = 0;
    };

    uint8_t adpcmDecodeBlock(const uint8_t *block, AdpcmState &st, int16_t *out);

    size_t adpcmDecode(const uint8_t *data, size_t blocks, AdpcmState &st, int16_t *out, uint8_t *endFlags);
}
