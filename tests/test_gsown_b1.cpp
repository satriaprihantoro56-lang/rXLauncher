// test_gsown_b1: tes PC (ASan + UBSan) untuk GS mandiri Etapa B1 & B2.
// Menguji: hlgs_state, hlgs_texcache, hlgs_vertex, SoftBackend end-to-end lewat Frontend,
// VkBackend::makePushConstants + stub, dan simbol ABI Bt4Gsx_* dari hlgs_export.cpp.
#include <cassert>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <vector>

#include "hlgs_frontend.h"
#include "hlgs_regs.h"
#include "hlgs_soft_backend.h"
#include "hlgs_state.h"
#include "hlgs_texcache.h"
#include "hlgs_vertex.h"
#include "hlgs_vk_backend.h"

extern "C" {
bool Bt4Gsx_NativeOn();
int Bt4Gsx_PageSize();
int Bt4Gsx_PresentRate();
void Bt4Gsx_WideCamera(bool);
void Bt4Gsx_LiveFight(bool);
void Bt4Gsx_Hold(int);
void Bt4Gsx_Stop();
}

#define CHECK(cond) do { if (!(cond)) { std::fprintf(stderr, "FAIL %s:%d: %s\n", __FILE__, __LINE__, #cond); std::exit(1); } } while (0)

namespace
{
    void pushQword(std::vector<uint8_t> &buf, uint64_t lo, uint64_t hi)
    {
        uint8_t q[16];
        std::memcpy(q, &lo, 8);
        std::memcpy(q + 8, &hi, 8);
        buf.insert(buf.end(), q, q + 16);
    }

    // Tag GIF PACKED dengan nreg=1, reg=A+D (0x0E)
    void beginAD(std::vector<uint8_t> &buf, uint32_t nloop, bool eop = true)
    {
        uint64_t lo = static_cast<uint64_t>(nloop) | (eop ? (1ull << 15) : 0ull) | (1ull << 60);
        uint64_t hi = 0x0Eull;
        pushQword(buf, lo, hi);
    }

    void writeAD(std::vector<uint8_t> &buf, uint8_t addr, uint64_t val)
    {
        pushQword(buf, val, addr);
    }

    uint64_t makeXYZ(int px, int py, uint32_t z, bool adc = false)
    {
        uint64_t x = static_cast<uint64_t>(px * 16) & 0xFFFFull;
        uint64_t y = static_cast<uint64_t>(py * 16) & 0xFFFFull;
        uint64_t v = x | (y << 16) | (static_cast<uint64_t>(z) << 32);
        (void)adc;
        return v;
    }

    uint64_t makeRGBAQ(uint8_t r, uint8_t g, uint8_t b, uint8_t a, float q = 1.0f)
    {
        uint32_t qb = 0;
        std::memcpy(&qb, &q, 4);
        return static_cast<uint64_t>(r) | (static_cast<uint64_t>(g) << 8) |
               (static_cast<uint64_t>(b) << 16) | (static_cast<uint64_t>(a) << 24) |
               (static_cast<uint64_t>(qb) << 32);
    }

    uint64_t makeUV(int u, int v)
    {
        return (static_cast<uint64_t>(u * 16) & 0x3FFFull) |
               ((static_cast<uint64_t>(v * 16) & 0x3FFFull) << 16);
    }

    uint64_t makeFrame(uint32_t fbp, uint32_t fbwPx, uint32_t psm = 0, uint32_t fbmsk = 0)
    {
        return (static_cast<uint64_t>(fbp) & 0x1FFull) |
               ((static_cast<uint64_t>(fbwPx / 64u) & 0x3Full) << 16) |
               ((static_cast<uint64_t>(psm) & 0x3Full) << 24) |
               (static_cast<uint64_t>(fbmsk) << 32);
    }

    uint64_t makeScissor(int x0, int x1, int y0, int y1)
    {
        return (static_cast<uint64_t>(x0) & 0x7FFull) |
               ((static_cast<uint64_t>(x1) & 0x7FFull) << 16) |
               ((static_cast<uint64_t>(y0) & 0x7FFull) << 32) |
               ((static_cast<uint64_t>(y1) & 0x7FFull) << 48);
    }

    uint64_t makeTex0(uint32_t tbp, uint32_t tbwPx, uint32_t psm, unsigned twLog2, unsigned thLog2,
                      bool tcc, unsigned tfx, uint32_t cbp = 0, uint32_t cpsm = 0)
    {
        return (static_cast<uint64_t>(tbp) & 0x3FFFull) |
               ((static_cast<uint64_t>(tbwPx / 64u) & 0x3Full) << 14) |
               ((static_cast<uint64_t>(psm) & 0x3Full) << 20) |
               ((static_cast<uint64_t>(twLog2) & 0xFull) << 26) |
               ((static_cast<uint64_t>(thLog2) & 0xFull) << 30) |
               (static_cast<uint64_t>(tcc ? 1 : 0) << 34) |
               ((static_cast<uint64_t>(tfx) & 0x3ull) << 35) |
               ((static_cast<uint64_t>(cbp) & 0x3FFFull) << 37) |
               ((static_cast<uint64_t>(cpsm) & 0xFull) << 51);
    }

    void appendUpload(std::vector<uint8_t> &buf, uint32_t dbp, uint32_t dbwPx, uint32_t dpsm,
                      uint32_t w, uint32_t h, const std::vector<uint8_t> &payload)
    {
        beginAD(buf, 4, false);
        const uint64_t bitblt = (static_cast<uint64_t>(dbp) << 32) |
                                (static_cast<uint64_t>(dbwPx / 64u) << 48) |
                                (static_cast<uint64_t>(dpsm) << 56);
        writeAD(buf, hlgs::reg::BITBLTBUF, bitblt);
        writeAD(buf, hlgs::reg::TRXPOS, 0);
        writeAD(buf, hlgs::reg::TRXREG, static_cast<uint64_t>(w) | (static_cast<uint64_t>(h) << 32));
        writeAD(buf, hlgs::reg::TRXDIR, 0); // host -> local

        const uint32_t qw = static_cast<uint32_t>((payload.size() + 15u) / 16u);
        // IMAGE tag (FLG = 2)
        uint64_t lo = static_cast<uint64_t>(qw) | (1ull << 15) | (2ull << 58);
        pushQword(buf, lo, 0);
        const size_t start = buf.size();
        buf.resize(start + static_cast<size_t>(qw) * 16u, 0);
        std::memcpy(buf.data() + start, payload.data(), payload.size());
    }
} // namespace

static void testStateAndHash()
{
    hlgs::Env env;
    env.ctx[0].frame = makeFrame(0, 64, 0, 0);
    env.ctx[0].scissor = makeScissor(0, 63, 0, 63);
    env.ctx[0].test = (1ull << 0) | (0ull << 1); // ATE=1, ATST=NEVER, AFAIL=KEEP
    env.ctx[0].zbuf = 100;

    hlgs::DrawCall c;
    c.kind = hlgs::DrawKind::Sprite;
    c.attr.tme = true;
    c.attr.fst = true;
    c.env = &env;
    c.ctx = &env.ctx[0];

    const hlgs::DrawParams p = hlgs::decodeDrawParams(c);
    CHECK(p.drop); // NEVER + KEEP
    CHECK(p.frame.fbp == 0 && p.frame.fbw == 64);
    CHECK(p.scissor.x0 == 0 && p.scissor.x1 == 63);

    hlgs::PipelineKey k1 = p.key, k2 = p.key;
    hlgs::PipelineKeyHash hasher;
    CHECK(k1 == k2);
    CHECK(hasher(k1) == hasher(k2));
    k2.kind = hlgs::DrawKind::Triangle;
    CHECK(!(k1 == k2));
    CHECK(hasher(k1) != hasher(k2));

    const hlgs::VkPushConstants pc = hlgs::VkBackend::makePushConstants(p, 640, 448);
    CHECK((pc.flags & 1u) != 0); // TME
    CHECK((pc.flags & (1u << 3)) != 0); // FST
    CHECK((pc.flags & (1u << 4)) != 0); // alphaTestEnable
}

static void testTexCache()
{
    hlgs::TextureCache cache(64u * 1024u);
    hlgs::Transfer t;
    t.dbp = 256; t.dbw = 1; t.dpsm = hl::gfx::kPsmCt32; t.rrw = 4; t.rrh = 4;
    std::vector<uint8_t> pixels(4 * 4 * 4, 0xCC);
    cache.beginUpload(t);
    cache.upload(pixels.data(), static_cast<uint32_t>(pixels.size()));
    cache.endUpload();

    const uint64_t tex0 = makeTex0(256, 64, hl::gfx::kPsmCt32, 2, 2, true, 1);
    hl::gfx::Texa texa{0, 0x80, false};
    hl::gfx::TexResult st = hl::gfx::TexResult::Ok;
    const hlgs::CachedTexture *c1 = cache.getOrDecode(tex0, texa, &st);
    CHECK(c1 != nullptr && st == hl::gfx::TexResult::Ok && c1->w == 4 && c1->h == 4);
    CHECK(cache.misses() == 1 && cache.hits() == 0);

    const hlgs::CachedTexture *c2 = cache.getOrDecode(tex0, texa, &st);
    CHECK(c2 == c1 && cache.hits() == 1);

    cache.flush();
    const hlgs::CachedTexture *c3 = cache.getOrDecode(tex0, texa, &st);
    CHECK(c3 != nullptr && cache.misses() == 2);

    cache.markRenderTarget(4);
    CHECK(cache.isRenderTarget(4 * 32));
    CHECK(!cache.isRenderTarget(5 * 32));
}

static void testVertexExpansion()
{
    hlgs::Env env;
    env.ctx[0].frame = makeFrame(0, 64);
    env.ctx[0].xyoffset = (10ull * 16ull) | ((20ull * 16ull) << 32);
    env.ctx[0].tex0 = makeTex0(0, 64, 0, 4, 4, true, 0); // 16x16

    hlgs::Vertex vs[2];
    vs[0].x = 12 * 16; vs[0].y = 22 * 16; vs[0].z = 100; vs[0].r = 10; vs[0].u = 0; vs[0].v = 0;
    vs[1].x = 26 * 16; vs[1].y = 36 * 16; vs[1].z = 500; vs[1].r = 200; vs[1].g = 50; vs[1].b = 25; vs[1].a = 128;
    vs[1].u = 16 * 16; vs[1].v = 16 * 16;

    hlgs::DrawCall call;
    call.kind = hlgs::DrawKind::Sprite;
    call.attr.fst = true;
    call.env = &env;
    call.ctx = &env.ctx[0];
    call.verts = vs;
    call.vertexCount = 2;
    call.primCount = 1;

    const hlgs::DrawParams p = hlgs::decodeDrawParams(call);
    std::vector<hlgs::GpuVertex> out;
    hlgs::expandVertices(call, p, out);
    CHECK(out.size() == 6);
    CHECK(std::fabs(out[0].x - 2.0f) < 1e-4f);
    CHECK(std::fabs(out[0].y - 2.0f) < 1e-4f);
    CHECK(std::fabs(out[0].r - 200.0f) < 1e-4f); // flat from vertex 2
    CHECK(std::fabs(out[0].z - 500.0f) < 1e-4f);
    CHECK(std::fabs(out[4].s - 1.0f) < 1e-4f && std::fabs(out[4].t - 1.0f) < 1e-4f);

    hlgs::ScissorRect sc;
    CHECK(hlgs::clampScissor({-5, -5, 100, 100}, 64, 48, sc));
    CHECK(sc.x0 == 0 && sc.y0 == 0 && sc.x1 == 63 && sc.y1 == 47);
}

static void testSoftBackendEndToEnd()
{
    hlgs::SoftBackend be(64, 64);
    hlgs::Frontend fe(be);

    std::vector<uint8_t> stream;

    // 1. Setup framebuffer, Z-buffer, scissor
    beginAD(stream, 6);
    writeAD(stream, hlgs::reg::FRAME_1, makeFrame(0, 64, 0, 0));
    writeAD(stream, hlgs::reg::ZBUF_1, 64);
    writeAD(stream, hlgs::reg::SCISSOR_1, makeScissor(0, 63, 0, 63));
    writeAD(stream, hlgs::reg::XYOFFSET_1, 0);
    writeAD(stream, hlgs::reg::COLCLAMP, 1);
    writeAD(stream, hlgs::reg::TEST_1, (1ull << 16) | (2ull << 17)); // ZTE=1, ZTST=GEQUAL

    // 2. Solid red sprite [0,0]..[32,32] at Z=100
    beginAD(stream, 4);
    writeAD(stream, hlgs::reg::PRIM, 6); // Sprite
    writeAD(stream, hlgs::reg::XYZ2, makeXYZ(0, 0, 100));
    writeAD(stream, hlgs::reg::RGBAQ, makeRGBAQ(255, 0, 0, 128));
    writeAD(stream, hlgs::reg::XYZ2, makeXYZ(32, 32, 100));

    // 3. Occluded green sprite [0,0]..[16,16] at Z=50 (harus GAGAL depth test)
    beginAD(stream, 3);
    writeAD(stream, hlgs::reg::XYZ2, makeXYZ(0, 0, 50));
    writeAD(stream, hlgs::reg::RGBAQ, makeRGBAQ(0, 255, 0, 128));
    writeAD(stream, hlgs::reg::XYZ2, makeXYZ(16, 16, 50));

    // 4. Semi-transparent blue sprite [16,16]..[32,32] at Z=200 (Cs*As + Cd*(1-As), As=0x40=0.5)
    beginAD(stream, 5);
    writeAD(stream, hlgs::reg::ALPHA_1, (0ull << 0) | (1ull << 2) | (0ull << 4) | (1ull << 6)); // (Cs - Cd)*As + Cd
    writeAD(stream, hlgs::reg::PRIM, 6 | (1ull << 6)); // Sprite + ABE
    writeAD(stream, hlgs::reg::XYZ2, makeXYZ(16, 16, 200));
    writeAD(stream, hlgs::reg::RGBAQ, makeRGBAQ(0, 0, 255, 64));
    writeAD(stream, hlgs::reg::XYZ2, makeXYZ(32, 32, 200));

    // 5. Upload CT32 4x4 yellow texture and draw textured sprite [32,0]..[48,16] (DECAL)
    std::vector<uint8_t> yellow(4 * 4 * 4);
    for (int i = 0; i < 16; ++i) { yellow[i * 4 + 0] = 255; yellow[i * 4 + 1] = 255; yellow[i * 4 + 2] = 0; yellow[i * 4 + 3] = 128; }
    appendUpload(stream, 2048, 64, hl::gfx::kPsmCt32, 4, 4, yellow);

    beginAD(stream, 7);
    writeAD(stream, hlgs::reg::TEX0_1, makeTex0(2048, 64, hl::gfx::kPsmCt32, 2, 2, true, 1)); // DECAL
    writeAD(stream, hlgs::reg::PRIM, 6 | (1ull << 4) | (1ull << 8)); // Sprite + TME + FST
    writeAD(stream, hlgs::reg::UV, makeUV(0, 0));
    writeAD(stream, hlgs::reg::XYZ2, makeXYZ(32, 0, 200));
    writeAD(stream, hlgs::reg::UV, makeUV(4, 4));
    writeAD(stream, hlgs::reg::RGBAQ, makeRGBAQ(128, 128, 128, 128));
    writeAD(stream, hlgs::reg::XYZ2, makeXYZ(48, 16, 200));

    // 6. Upload T8 4x4 + CT32 CLUT (index 1 = cyan) and draw sprite [48,0]..[64,16]
    std::vector<uint8_t> clut(16 * 16 * 4, 0);
    clut[1 * 4 + 0] = 0; clut[1 * 4 + 1] = 255; clut[1 * 4 + 2] = 255; clut[1 * 4 + 3] = 128;
    appendUpload(stream, 3072, 64, hl::gfx::kPsmCt32, 16, 16, clut);
    std::vector<uint8_t> t8(4 * 4, 1);
    appendUpload(stream, 4096, 64, hl::gfx::kPsmT8, 4, 4, t8);

    beginAD(stream, 7);
    writeAD(stream, hlgs::reg::TEX0_1, makeTex0(4096, 64, hl::gfx::kPsmT8, 2, 2, true, 1, 3072, hl::gfx::kPsmCt32));
    writeAD(stream, hlgs::reg::PRIM, 6 | (1ull << 4) | (1ull << 8));
    writeAD(stream, hlgs::reg::UV, makeUV(0, 0));
    writeAD(stream, hlgs::reg::XYZ2, makeXYZ(48, 0, 200));
    writeAD(stream, hlgs::reg::UV, makeUV(4, 4));
    writeAD(stream, hlgs::reg::RGBAQ, makeRGBAQ(128, 128, 128, 128));
    writeAD(stream, hlgs::reg::XYZ2, makeXYZ(64, 16, 200));

    // 7. localToLocal copy [0,0]..[8,8] -> FBP=32 (dbp = 32*32)
    beginAD(stream, 4);
    writeAD(stream, hlgs::reg::BITBLTBUF, (0ull << 0) | ((32ull * 32ull) << 32));
    writeAD(stream, hlgs::reg::TRXPOS, 0);
    writeAD(stream, hlgs::reg::TRXREG, 8ull | (8ull << 32));
    writeAD(stream, hlgs::reg::TRXDIR, 2);

    fe.path(2, stream.data(), static_cast<uint32_t>(stream.size()));
    fe.flush();

    const hlgs::SoftBuffer *fb0 = be.findBuffer(0);
    CHECK(fb0 != nullptr);
    auto px = [&](const hlgs::SoftBuffer *b, int x, int y) {
        return b->rgba.data() + (static_cast<size_t>(y) * b->w + x) * 4u;
    };

    // Pixel (4,4): tetap merah (green sprite ditolak Z-buffer!)
    CHECK(px(fb0, 4, 4)[0] == 255 && px(fb0, 4, 4)[1] == 0 && px(fb0, 4, 4)[2] == 0);
    // Pixel (20,20): merah 50% + biru 50%
    CHECK(px(fb0, 20, 20)[0] >= 126 && px(fb0, 20, 20)[0] <= 129);
    CHECK(px(fb0, 20, 20)[2] >= 126 && px(fb0, 20, 20)[2] <= 129);
    // Pixel (36,4): kuning dari tekstur CT32
    CHECK(px(fb0, 36, 4)[0] == 255 && px(fb0, 36, 4)[1] == 255 && px(fb0, 36, 4)[2] == 0);
    // Pixel (52,4): cyan dari tekstur T8 + CLUT
    CHECK(px(fb0, 52, 4)[0] == 0 && px(fb0, 52, 4)[1] == 255 && px(fb0, 52, 4)[2] == 255);

    // localToLocal verification
    const hlgs::SoftBuffer *fb32 = be.findBuffer(32);
    CHECK(fb32 != nullptr && px(fb32, 2, 2)[0] == 255 && px(fb32, 2, 2)[1] == 0);

    // Download / ReadFIFO2 verification: baca piksel (4,4) dari FBP=0
    std::vector<uint8_t> dlCmd;
    beginAD(dlCmd, 4);
    writeAD(dlCmd, hlgs::reg::BITBLTBUF, 0);
    writeAD(dlCmd, hlgs::reg::TRXPOS, 4ull | (4ull << 16));
    writeAD(dlCmd, hlgs::reg::TRXREG, 4ull | (1ull << 32));
    writeAD(dlCmd, hlgs::reg::TRXDIR, 1);
    fe.path(2, dlCmd.data(), static_cast<uint32_t>(dlCmd.size()));
    uint8_t rb[16] = {};
    const uint32_t got = fe.readFifo(1, rb);
    CHECK(got == 16 && rb[0] == 255 && rb[1] == 0 && rb[2] == 0 && rb[3] == 128);

    // PPM export verification
    CHECK(be.writePpm(0, "/tmp/test_gsown_b1.ppm"));
    CHECK(be.stats().pixelsFailedZ > 0);

    // VSync check
    uint8_t priv[8192] = {};
    priv[0] = 1; // EN1
    fe.privRegs(priv);
    fe.vsync(0);
    CHECK(be.stats().vsyncs == 1 && be.displayBuffer() == fb0);
}

static void testAbiExports()
{
    CHECK(Bt4Gsx_NativeOn() == true);
    CHECK(Bt4Gsx_PageSize() >= 4096);
    CHECK(Bt4Gsx_PresentRate() == 60);
    Bt4Gsx_WideCamera(true);
    Bt4Gsx_LiveFight(true);
    Bt4Gsx_Hold(0);
    Bt4Gsx_Stop();

    hlgs::VkBackendConfig cfg;
    hlgs::VkBackend vk(cfg);
    CHECK(!vk.init()); // no Vulkan in PC test sandbox
}

int main()
{
    testStateAndHash();
    testTexCache();
    testVertexExpansion();
    testSoftBackendEndToEnd();
    testAbiExports();
    std::printf("test_gsown_b1: ok\n");
    return 0;
}
