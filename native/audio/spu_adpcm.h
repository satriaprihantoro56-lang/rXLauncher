#pragma once
// SPU2 / VAG ADPCM: 16-byte blocks -> 28 PCM16 samples each.
//   byte 0: low nibble = shift (0..12), high nibble = predictor index (0..4)
//   byte 1: flags: bit0 = end, bit1 = loop (repeat), bit2 = loop start
//   bytes 2..15: 28 4-bit samples, low nibble first
// Predictor filters (x/64): {0,0} {60,0} {115,-52} {98,-55} {122,-60}.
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

    // Decodes one block. Returns the flags byte. `out` holds 28 samples.
    uint8_t adpcmDecodeBlock(const uint8_t *block, AdpcmState &st, int16_t *out);

    // Decodes up to `maxBlocks` blocks, stopping after one with the end flag (loop handling is the voice's job).
    // Returns the number of samples written; `endFlags` gets the last block's flags.
    size_t adpcmDecode(const uint8_t *data, size_t blocks, AdpcmState &st, int16_t *out, uint8_t *endFlags);
} // namespace hl::audio
