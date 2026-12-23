#pragma once
// Tahap 3/5: textures from what the game uploads (host -> local memory transfers), without the GS's swizzled memory.
// A port of the upload path of hl_native.cpp (beginTransfer / receiveImage / resolveTexture / decode), which draws the fights
// today, plus the direct formats it does not read (CT32, CT24, CT16), which in a menu are everywhere.
//
// Why no swizzle tables: the data of a transfer arrives as a plain rectangle in raster order; only the GS's memory is swizzled. A
// texture uploaded whole (TRXPOS 0,0, the width of the texture) is already the image. For tiled/strip uploads (e.g. FMV slices
// uploaded with TRXPOS.DSAX/DSAY into the same DBP/PSM/DBW), UploadTracker preserves and composites each strip into the canvas
// instead of clearing previous strips.
//
// Alpha stays as the GS holds it (0x80 = 1.0): scaling is the shader's.
#include <cstddef>
#include <cstdint>
#include <unordered_map>
#include <vector>

namespace hl::gfx
{
    enum : uint32_t
    {
        kPsmCt32 = 0x00, kPsmCt24 = 0x01, kPsmCt16 = 0x02, kPsmCt16S = 0x0A, kPsmT8 = 0x13, kPsmT4 = 0x14,
        kPsmT8H = 0x1B, kPsmT4HL = 0x24, kPsmT4HH = 0x2C
    };

    struct Upload
    {
        uint64_t bitbltbuf = 0, trxpos = 0, trxreg = 0;
        std::vector<uint8_t> bytes;
        uint32_t w = 0, h = 0, psm = 0;
        uint32_t dbw = 0;
        bool tiled = false;
        bool complete = false;
        uint64_t hash = 0; // of the last completed data: the same bytes sent again keep the same value
    };

    class UploadTracker
    {
    public:
        // The class of a format: the uploads are kept per class and DBP. -1: not one this reads.
        static int psmClass(uint32_t psm);
        static uint32_t bitsPerPixel(uint32_t psm);

        // TRXDIR = 0 (host to local): what the registers hold now says what the next image data is.
        void begin(uint64_t bitbltbuf, uint64_t trxpos, uint64_t trxreg);
        // Image data (as many bytes as came). True when it completed the upload.
        bool receive(const uint8_t *data, size_t size);
        const Upload *find(int cls, uint32_t dbp) const;
        // TRXDIR = 2 (local to local): copy an uploaded slot from sbp to dbp so VRAM copies resolve.
        bool copySlot(uint32_t sbp, uint32_t spsm, uint32_t dbp, uint32_t dpsm);
        const Upload *current() const { return m_current; }

    private:
        std::unordered_map<uint32_t, Upload> m_slots[8];
        Upload *m_current = nullptr;
        size_t m_need = 0;
        // Pending transfer strip buffer (composited into m_current on completion when tiled).
        std::vector<uint8_t> m_stripBytes;
        uint64_t m_stripBb = 0;
        uint64_t m_stripTrxpos = 0;
        uint64_t m_stripTrxreg = 0;
        uint32_t m_stripW = 0;
        uint32_t m_stripH = 0;
        uint32_t m_stripDsax = 0;
        uint32_t m_stripDsay = 0;
        uint32_t m_stripDbw = 0;
        uint32_t m_stripPsm = 0;
    };

    struct Texa { uint8_t ta0 = 0, ta1 = 0x80; bool aem = false; };

    enum class TexResult : uint8_t
    {
        Ok,
        BadFormat,      // a psm or size this does not read
        NotUploaded,    // no upload for this TBP (it lives in memory or in a target)
        Incomplete,     // the upload is not all here, or does not start at 0,0, or is smaller than the texture
        NoClut,         // a palette format without its CLUT upload, or a CLUT it cannot read (CSM2, CT16)
    };

    struct Texture
    {
        int w = 0, h = 0;
        std::vector<uint8_t> rgba; // w * h * 4
    };

    // The texture a TEX0 means: TBP0 0..13, PSM 20..25, TW 26..29, TH 30..33, CBP 37..50, CPSM 51..54, CSM 55, CSA 56..60.
    TexResult resolveTexture(const UploadTracker &uploads, uint64_t tex0, const Texa &texa, Texture &out);
    const char *texResultName(TexResult r);
} // namespace hl::gfx
