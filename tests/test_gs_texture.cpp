// gfx/gs_texture: the upload path of hl_native.cpp (T8 with the CLUT's block order, T4 nibbles) and the direct formats it lacks.
#include "gfx/gs_texture.h"

#include <cstdio>
#include <cstring>

using namespace hl::gfx;

static int g_fail = 0;
static void expect(bool ok, const char *what)
{
    if (!ok) { std::fprintf(stderr, "FAIL: %s\n", what); ++g_fail; }
}

static uint64_t bitblt(uint32_t dbp, uint32_t dbw, uint32_t dpsm) { return (uint64_t(dbp) << 32) | (uint64_t(dbw) << 48) | (uint64_t(dpsm) << 56); }
static uint64_t trxreg(uint32_t w, uint32_t h) { return uint64_t(w) | (uint64_t(h) << 32); }
static uint64_t tex0(uint32_t tbp, uint32_t psm, uint32_t tw, uint32_t th, uint32_t cbp = 0, uint32_t cpsm = 0, uint32_t csm = 0, uint32_t csa = 0)
{
    return uint64_t(tbp) | (uint64_t(psm) << 20) | (uint64_t(tw) << 26) | (uint64_t(th) << 30) | (uint64_t(cbp) << 37) | (uint64_t(cpsm) << 51) |
           (uint64_t(csm) << 55) | (uint64_t(csa) << 56);
}
static void upload(UploadTracker &t, uint32_t dbp, uint32_t psm, uint32_t w, uint32_t h, const std::vector<uint8_t> &data, uint64_t pos = 0)
{
    t.begin(bitblt(dbp, w / 64 ? w / 64 : 1, psm), pos, trxreg(w, h));
    t.receive(data.data(), data.size());
}
static uint32_t pix(const Texture &t, int x, int y) { uint32_t v; std::memcpy(&v, &t.rgba[(size_t(y) * t.w + x) * 4], 4); return v; }

int main()
{
    // ---- the tracker
    {
        UploadTracker t;
        t.begin(bitblt(0x100, 2, kPsmT8), 0, trxreg(128, 4));
        std::vector<uint8_t> data(128 * 4, 7);
        expect(!t.receive(data.data(), 100), "partial data does not complete");
        expect(t.find(1, 0x100) && !t.find(1, 0x100)->complete, "incomplete upload is visible but not complete");
        expect(t.receive(data.data(), 128 * 4 - 100), "the rest completes it");
        expect(t.find(1, 0x100)->complete && t.find(1, 0x100)->w == 128 && t.find(1, 0x100)->h == 4, "size from TRXREG");
        expect(t.find(0, 0x100) == nullptr, "classes are separate");
        t.begin(bitblt(0x100, 2, kPsmT8), 0, trxreg(64, 2));
        expect(!t.find(1, 0x100)->complete && t.find(1, 0x100)->bytes.empty(), "a new upload to the same TBP replaces the old one");
        t.begin(bitblt(0x200, 1, 0x30), 0, trxreg(8, 8));
        expect(t.current() == nullptr && !t.receive(data.data(), 4), "a format it does not read is ignored");
        expect(UploadTracker::bitsPerPixel(kPsmCt24) == 24 && UploadTracker::bitsPerPixel(kPsmCt16) == 16 && UploadTracker::bitsPerPixel(kPsmT4) == 4, "bits per pixel");
    }
    // ---- T8: the CLUT's own order of blocks (bits 3 and 4 of the index swap)
    {
        UploadTracker t;
        std::vector<uint8_t> clut(1024);
        for (uint32_t i = 0; i < 256; ++i) { const uint32_t c = 0xFF000000u | (i * 0x010101u); std::memcpy(&clut[i * 4], &c, 4); }
        upload(t, 0x50, kPsmCt32, 16, 16, clut);
        std::vector<uint8_t> idx(64 * 64);
        for (size_t i = 0; i < idx.size(); ++i) idx[i] = static_cast<uint8_t>(i);
        upload(t, 0x10, kPsmT8, 64, 64, idx);
        Texture tx;
        expect(resolveTexture(t, tex0(0x10, kPsmT8, 6, 6, 0x50), Texa{}, tx) == TexResult::Ok, "T8 resolves");
        expect(tx.w == 64 && tx.h == 64, "size from TW/TH");
        auto swapped = [](uint32_t i) { return (i & 0xE7u) | ((i & 8u) << 1) | ((i & 16u) >> 1); };
        bool ok = true;
        for (int i = 0; i < 64 * 64; ++i)
        {
            const uint32_t want = 0xFF000000u | (swapped(uint8_t(i)) * 0x010101u);
            if (pix(tx, i % 64, i / 64) != want) { ok = false; break; }
        }
        expect(ok, "every T8 index goes through the swapped CLUT order");
        expect((pix(tx, 8, 0) & 0xFFu) == 0x10 && (pix(tx, 16, 0) & 0xFFu) == 0x08, "index 8 reads entry 16 and 16 reads 8");
        expect((pix(tx, 7, 0) & 0xFFu) == 7 && (pix(tx, 32, 0) & 0xFFu) == 32, "indices outside the swapped bits are straight");
        // a texture smaller than its upload: the stride is the upload's width
        expect(resolveTexture(t, tex0(0x10, kPsmT8, 5, 5, 0x50), Texa{}, tx) == TexResult::Ok && tx.w == 32, "a 32x32 texture out of a 64 wide upload");
        const uint32_t row1 = pix(tx, 0, 1);
        expect((row1 & 0xFFu) == (swapped(64) & 0xFFu), "row 1 is index 64");
    }
    // ---- T4: low nibble first, CSA picks the palette
    {
        UploadTracker t;
        std::vector<uint8_t> clut(1024);
        for (uint32_t i = 0; i < 256; ++i) { const uint32_t c = 0xFF000000u | (i << 8); std::memcpy(&clut[i * 4], &c, 4); }
        upload(t, 0x60, kPsmCt32, 16, 16, clut);
        std::vector<uint8_t> nib(32 * 32 / 2);
        for (size_t i = 0; i < nib.size(); ++i) nib[i] = static_cast<uint8_t>(((i * 2 + 1) & 15) << 4 | ((i * 2) & 15)); // pixel n holds n & 15
        upload(t, 0x20, kPsmT4, 32, 32, nib);
        Texture tx;
        expect(resolveTexture(t, tex0(0x20, kPsmT4, 5, 5, 0x60, 0, 0, 0), Texa{}, tx) == TexResult::Ok, "T4 resolves");
        expect(((pix(tx, 0, 0) >> 8) & 0xFF) == 0 && ((pix(tx, 1, 0) >> 8) & 0xFF) == 1 && ((pix(tx, 5, 0) >> 8) & 0xFF) == 5, "low nibble first");
        expect(resolveTexture(t, tex0(0x20, kPsmT4, 5, 5, 0x60, 0, 0, 3), Texa{}, tx) == TexResult::Ok, "T4 with CSA 3");
        expect(((pix(tx, 1, 0) >> 8) & 0xFF) == 3 * 16 + 1, "CSA 3 starts the palette at entry 48");
    }
    // ---- direct formats
    {
        UploadTracker t;
        std::vector<uint8_t> ct32(8 * 8 * 4);
        for (size_t i = 0; i < ct32.size(); ++i) ct32[i] = static_cast<uint8_t>(i * 3);
        upload(t, 0x30, kPsmCt32, 8, 8, ct32);
        Texture tx;
        expect(resolveTexture(t, tex0(0x30, kPsmCt32, 3, 3), Texa{}, tx) == TexResult::Ok, "CT32 resolves with no CLUT");
        expect(std::memcmp(tx.rgba.data(), ct32.data(), ct32.size()) == 0, "CT32 is the upload, byte for byte");

        std::vector<uint8_t> ct24(8 * 8 * 3, 0);
        ct24[0] = 10; ct24[1] = 20; ct24[2] = 30;   // pixel 0
        // pixel 1 stays black
        ct24[6] = 1;                                 // pixel 2: not black
        upload(t, 0x31, kPsmCt24, 8, 8, ct24);
        Texa texa; texa.ta0 = 0x40; texa.aem = false;
        expect(resolveTexture(t, tex0(0x31, kPsmCt24, 3, 3), texa, tx) == TexResult::Ok, "CT24 resolves");
        expect(tx.rgba[0] == 10 && tx.rgba[1] == 20 && tx.rgba[2] == 30 && tx.rgba[3] == 0x40, "CT24 colour, alpha from TA0");
        expect(tx.rgba[7] == 0x40, "black is opaque without AEM");
        texa.aem = true;
        resolveTexture(t, tex0(0x31, kPsmCt24, 3, 3), texa, tx);
        expect(tx.rgba[7] == 0 && tx.rgba[3] == 0x40 && tx.rgba[11] == 0x40, "AEM: black is transparent, the rest is not");

        std::vector<uint8_t> ct16(8 * 8 * 2, 0);
        const uint16_t px0 = 31 | (16 << 5) | (8 << 10) | 0x8000, px1 = 31 | (16 << 5) | (8 << 10), px2 = 0x8000;
        std::memcpy(&ct16[0], &px0, 2); std::memcpy(&ct16[2], &px1, 2); std::memcpy(&ct16[4], &px2, 2);
        upload(t, 0x32, kPsmCt16, 8, 8, ct16);
        Texa t16; t16.ta0 = 0; t16.ta1 = 0x80; t16.aem = true;
        expect(resolveTexture(t, tex0(0x32, kPsmCt16, 3, 3), t16, tx) == TexResult::Ok, "CT16 resolves");
        expect(tx.rgba[0] == 31 * 8 && tx.rgba[1] == 16 * 8 && tx.rgba[2] == 8 * 8, "5 bit channels fill the high bits");
        expect(tx.rgba[3] == 0x80 && tx.rgba[7] == 0, "bit 15 picks TA1, clear picks TA0");
        expect(tx.rgba[11] == 0, "AEM: a black pixel is transparent even with bit 15 set");
        expect(tx.rgba[7] == 0, "bit 15 clear takes TA0 (0 here)");
    }
    // ---- what it refuses
    {
        UploadTracker t;
        Texture tx;
        expect(resolveTexture(t, tex0(0x10, kPsmT8, 6, 6), Texa{}, tx) == TexResult::NotUploaded, "no upload: it lives in memory");
        expect(resolveTexture(t, tex0(0x10, 0x30, 6, 6), Texa{}, tx) == TexResult::BadFormat, "unknown format");
        expect(resolveTexture(t, tex0(0x10, kPsmT8, 11, 6), Texa{}, tx) == TexResult::BadFormat, "2048 wide is out");
        std::vector<uint8_t> idx(64 * 64, 1), clut(1024, 0);
        upload(t, 0x10, kPsmT8, 64, 64, idx);
        expect(resolveTexture(t, tex0(0x10, kPsmT8, 6, 6, 0x50), Texa{}, tx) == TexResult::NoClut, "palette format without its CLUT");
        upload(t, 0x50, kPsmCt32, 16, 16, clut);
        expect(resolveTexture(t, tex0(0x10, kPsmT8, 6, 6, 0x50, 0, 1), Texa{}, tx) == TexResult::NoClut, "CSM2 is not read");
        expect(resolveTexture(t, tex0(0x10, kPsmT8, 6, 6, 0x50, 2), Texa{}, tx) == TexResult::NoClut, "a 16 bit CLUT is not read");
        expect(resolveTexture(t, tex0(0x10, kPsmT8, 6, 6, 0x50), Texa{}, tx) == TexResult::Ok, "and with a good CLUT it resolves");
        upload(t, 0x10, kPsmT8, 64, 64, idx, 0x10); // TRXPOS not 0,0
        expect(resolveTexture(t, tex0(0x10, kPsmT8, 6, 6, 0x50), Texa{}, tx) == TexResult::Incomplete, "an upload that does not start at 0,0");
        upload(t, 0x10, kPsmT8, 32, 32, std::vector<uint8_t>(32 * 32, 1));
        expect(resolveTexture(t, tex0(0x10, kPsmT8, 6, 6, 0x50), Texa{}, tx) == TexResult::Incomplete, "an upload smaller than the texture");
        t.begin(bitblt(0x10, 1, kPsmT8), 0, trxreg(64, 64));
        expect(resolveTexture(t, tex0(0x10, kPsmT8, 6, 6, 0x50), Texa{}, tx) == TexResult::Incomplete, "an upload still arriving");
    }
    if (g_fail == 0) std::puts("test_gs_texture: OK");
    return g_fail == 0 ? 0 : 1;
}
