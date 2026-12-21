// hlgs: registradores do GS (endereços A+D), campos de bits e tamanho de pixel por PSM.
// Valores conferidos com o manual do GS (EE User's Manual / GS User's Manual). Header só.
#pragma once
#include <cstdint>

namespace hlgs
{
    constexpr uint64_t bits(uint64_t v, unsigned lo, unsigned n)
    {
        return (v >> lo) & (n >= 64 ? ~0ull : ((1ull << n) - 1ull));
    }

    namespace reg
    {
        enum : uint8_t
        {
            PRIM = 0x00, RGBAQ = 0x01, ST = 0x02, UV = 0x03, XYZF2 = 0x04, XYZ2 = 0x05,
            TEX0_1 = 0x06, TEX0_2 = 0x07, CLAMP_1 = 0x08, CLAMP_2 = 0x09, FOG = 0x0A,
            XYZF3 = 0x0C, XYZ3 = 0x0D, AD = 0x0E, NOP = 0x0F,
            TEX1_1 = 0x14, TEX1_2 = 0x15, TEX2_1 = 0x16, TEX2_2 = 0x17,
            XYOFFSET_1 = 0x18, XYOFFSET_2 = 0x19, PRMODECONT = 0x1A, PRMODE = 0x1B, TEXCLUT = 0x1C,
            SCANMSK = 0x22, MIPTBP1_1 = 0x34, MIPTBP1_2 = 0x35, MIPTBP2_1 = 0x36, MIPTBP2_2 = 0x37,
            TEXA = 0x3B, FOGCOL = 0x3D, TEXFLUSH = 0x3F,
            SCISSOR_1 = 0x40, SCISSOR_2 = 0x41, ALPHA_1 = 0x42, ALPHA_2 = 0x43, DIMX = 0x44, DTHE = 0x45,
            COLCLAMP = 0x46, TEST_1 = 0x47, TEST_2 = 0x48, PABE = 0x49, FBA_1 = 0x4A, FBA_2 = 0x4B,
            FRAME_1 = 0x4C, FRAME_2 = 0x4D, ZBUF_1 = 0x4E, ZBUF_2 = 0x4F,
            BITBLTBUF = 0x50, TRXPOS = 0x51, TRXREG = 0x52, TRXDIR = 0x53, HWREG = 0x54,
            SIGNAL = 0x60, FINISH = 0x61, LABEL = 0x62
        };
    }

    // Bits por pixel de uma PSM (0 = PSM desconhecida).
    inline uint32_t psmBits(uint32_t psm)
    {
        switch (psm)
        {
        case 0x00: case 0x30: return 32;                    // CT32, Z32
        case 0x01: case 0x31: return 24;                    // CT24, Z24
        case 0x02: case 0x0A: case 0x32: case 0x3A: return 16; // CT16, CT16S, Z16, Z16S
        case 0x13: case 0x1B: return 8;                     // T8, T8H
        case 0x14: case 0x24: case 0x2C: return 4;          // T4, T4HL, T4HH
        default: return 0;
        }
    }
} // namespace hlgs
