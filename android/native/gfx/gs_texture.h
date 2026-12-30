#pragma once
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
        uint64_t hash = 0;
    };

    class UploadTracker
    {
    public:
        static int psmClass(uint32_t psm);
        static uint32_t bitsPerPixel(uint32_t psm);

        void begin(uint64_t bitbltbuf, uint64_t trxpos, uint64_t trxreg);
        bool receive(const uint8_t *data, size_t size);
        const Upload *find(int cls, uint32_t dbp) const;
        bool copySlot(uint32_t sbp, uint32_t spsm, uint32_t dbp, uint32_t dpsm);
        const Upload *current() const { return m_current; }

    private:
        std::unordered_map<uint32_t, Upload> m_slots[8];
        Upload *m_current = nullptr;
        size_t m_need = 0;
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
        BadFormat,
        NotUploaded,
        Incomplete,
        NoClut,
    };

    struct Texture
    {
        int w = 0, h = 0;
        std::vector<uint8_t> rgba;
    };

    TexResult resolveTexture(const UploadTracker &uploads, uint64_t tex0, const Texa &texa, Texture &out);
    const char *texResultName(TexResult r);
}
