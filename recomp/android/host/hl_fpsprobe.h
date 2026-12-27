#pragma once
// F2: cari field fighter yang berubah per langkah logika (penghitung, gerak, animasi).
// Aktif dengan HL_FPSPROBE=1 di hl_env.txt. Hanya membaca memori game.
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>

namespace hl_fpsprobe
{
    constexpr uint32_t kBytes = 0x800u, kWords = kBytes / 4u, kWindow = 250u;
    struct State
    {
        uint32_t fighter = 0u, samples = 0u, prev[kWords] = {};
        uint16_t changed[kWords] = {}, step1[kWords] = {}, small[kWords] = {};
        float sum[kWords] = {};
    };

    inline void sample(State &s, uint32_t fighter, const uint8_t *data, std::FILE *out)
    {
        uint32_t now[kWords];
        std::memcpy(now, data, kBytes);
        if (s.fighter != fighter)
        {
            s = State{};
            s.fighter = fighter;
            std::memcpy(s.prev, now, kBytes);
            return;
        }
        for (uint32_t i = 0; i < kWords; ++i)
        {
            if (now[i] == s.prev[i])
                continue;
            ++s.changed[i];
            const int32_t d = static_cast<int32_t>(now[i] - s.prev[i]);
            if (d == 1 || d == -1)
                ++s.step1[i];
            float a, b;
            std::memcpy(&a, &s.prev[i], 4);
            std::memcpy(&b, &now[i], 4);
            if (std::isfinite(a) && std::isfinite(b) && std::fabs(a) < 1.0e6f && std::fabs(b) < 1.0e6f && std::fabs(b - a) > 1.0e-4f)
            {
                ++s.small[i];
                s.sum[i] += std::fabs(b - a);
            }
            s.prev[i] = now[i];
        }
        if (++s.samples < kWindow)
            return;
        for (uint32_t i = 0; i < kWords; ++i)
        {
            if (s.step1[i] >= kWindow / 5u)
                std::fprintf(out, "[fps] f 0x%x +0x%03x hitung %u/%u\n", fighter, i * 4u, s.step1[i], s.samples);
            else if (s.small[i] >= kWindow / 5u)
                std::fprintf(out, "[fps] f 0x%x +0x%03x float %u/%u rata %.4f\n", fighter, i * 4u, s.small[i], s.samples,
                             static_cast<double>(s.sum[i] / s.small[i]));
        }
        s.samples = 0u;
        std::memset(s.changed, 0, sizeof(s.changed));
        std::memset(s.step1, 0, sizeof(s.step1));
        std::memset(s.small, 0, sizeof(s.small));
        std::memset(s.sum, 0, sizeof(s.sum));
    }
}
