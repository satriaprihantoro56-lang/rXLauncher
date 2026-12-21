// Ponta a ponta no PC: pacotes GIF -> hlgs::Frontend -> hlgs::RrBackend -> GSCpuBackend do Rumble -> pixels.
// Verifica a leitura do stream *e* a tradução para o renderizador, sem ARMSX2. Sintético (contrato do manual do GS).
#include <cstdio>
#include <cstring>
#include <vector>
#include "hlgs_frontend.h"
#include "hlgs_rr_backend.h"
#include "runtime/gs/gs_cpu_backend.h"

using namespace hlgs;
static int g_fail = 0;
#define CHECK(c) do { if (!(c)) { std::fprintf(stderr, "FALHOU %s:%d  %s\n", __FILE__, __LINE__, #c); ++g_fail; } } while (0)

struct Gif
{
    std::vector<uint8_t> b;
    void dw(uint64_t v) { const uint8_t *p = reinterpret_cast<const uint8_t *>(&v); b.insert(b.end(), p, p + 8); }
    void qw(uint64_t lo, uint64_t hi) { dw(lo); dw(hi); }
    void tag(uint32_t nloop, unsigned flg, unsigned nreg, std::initializer_list<unsigned> regs, bool eop = true)
    {
        uint64_t lo = nloop | (uint64_t(eop) << 15) | (uint64_t(flg) << 58) | (uint64_t(nreg & 15) << 60), hi = 0;
        unsigned i = 0;
        for (unsigned r : regs) hi |= uint64_t(r) << (4 * i++);
        qw(lo, hi);
    }
    void ad(uint8_t addr, uint64_t v) { tag(1, 0, 1, {14}); qw(v, addr); }
    // sprite/triângulo PACKED com cor; (x,y) em pixels de tela, offset de 1024 aplicado pelo XYOFFSET
    void vtx(int x, int y, uint32_t rgba, uint32_t z = 0)
    {
        qw((rgba & 255) | (uint64_t((rgba >> 8) & 255) << 32), ((rgba >> 16) & 255) | (uint64_t(rgba >> 24) << 32));
        qw(uint64_t(x * 16 + 1024 * 16) | (uint64_t(y * 16 + 1024 * 16) << 32), uint64_t(z) << 4);
    }
    void vtxUV(int x, int y, int u, int v)
    {
        qw(0x80 | (uint64_t(0x80) << 32), 0x80 | (uint64_t(0x80) << 32));          // RGBAQ neutro (128)
        qw(uint64_t(u * 16) | (uint64_t(v * 16) << 32), 0);                         // UV
        qw(uint64_t(x * 16 + 1024 * 16) | (uint64_t(y * 16 + 1024 * 16) << 32), 0); // XYZ2
    }
};

static void setup(Gif &g, uint32_t w, uint32_t h)
{
    g.ad(0x4C, 0ull | (uint64_t(w / 64) << 16));                                  // FRAME_1: fbp 0, CT32
    g.ad(0x40, uint64_t(w - 1) << 16 | uint64_t(h - 1) << 48);                    // SCISSOR_1
    g.ad(0x18, (1024ull << 4) | (1024ull << 36));                                 // XYOFFSET_1
    g.ad(0x4E, uint64_t(1) << 32);                                                 // ZBUF_1: zmask (sem escrita de Z)
    g.ad(0x47, (1ull << 16) | (1ull << 17));                                       // TEST_1: ZTE=1, ZTST=ALWAYS (ZTST=0 seria NEVER)
}

static void upload(Gif &g, uint32_t dbp, uint32_t dbw, uint32_t w, uint32_t h, const std::vector<uint32_t> &px)
{
    g.ad(0x50, uint64_t(dbp) << 32 | uint64_t(dbw) << 48);                        // BITBLTBUF (dpsm 0 = CT32)
    g.ad(0x51, 0);
    g.ad(0x52, uint64_t(w) | uint64_t(h) << 32);
    g.ad(0x53, 0);                                                                 // host -> local
    g.tag(uint32_t((px.size() * 4 + 15) / 16), 2, 0, {});
    for (uint32_t p : px) { uint64_t v = p; g.b.insert(g.b.end(), reinterpret_cast<uint8_t *>(&v), reinterpret_cast<uint8_t *>(&v) + 4); }
    while (g.b.size() % 16) g.b.push_back(0);
}

static std::vector<uint32_t> readBack(Frontend &fe, uint32_t x, uint32_t y, uint32_t w, uint32_t h, uint32_t fbw = 10)
{
    Gif g;
    g.ad(0x50, uint64_t(0) << 0 | uint64_t(fbw) << 16);                            // sbp 0, sbw, spsm CT32
    g.ad(0x51, uint64_t(x) | uint64_t(y) << 16);
    g.ad(0x52, uint64_t(w) | uint64_t(h) << 32);
    g.ad(0x53, 1);                                                                 // local -> host
    fe.path(3, g.b.data(), uint32_t(g.b.size()));
    std::vector<uint32_t> out(w * h);
    fe.readFifo(uint32_t((out.size() * 4 + 15) / 16), reinterpret_cast<uint8_t *>(out.data()));
    return out;
}

int main()
{
    RrBackend be(std::make_unique<GSCpuBackend>());
    Frontend fe(be);
    auto feed = [&](const Gif &g) { fe.path(3, g.b.data(), uint32_t(g.b.size())); fe.flush(); };

    { // 1. sprite chapado: preenche exatamente o retângulo, nada fora
        Gif g; setup(g, 640, 448);
        g.ad(0x00, 6);                                                              // PRIM sprite
        g.tag(2, 0, 2, {1, 5});
        g.vtx(10, 20, 0x80FF4020); g.vtx(30, 40, 0x80FF4020);
        feed(g);
        auto px = readBack(fe, 8, 18, 24, 24);
        CHECK(px[(2) * 24 + 2] == 0x80FF4020);        // (10,20) dentro (canto superior esquerdo incluso)
        CHECK(px[(21) * 24 + 21] == 0x80FF4020);      // (29,39) dentro
        CHECK(px[0] == 0);                             // (8,18) fora
        CHECK(px[22 * 24 + 22] == 0);                  // (30,40) fora (limite exclusivo)
    }
    { // 2. triângulo chapado: o centro pinta, o canto oposto não
        Gif g; setup(g, 640, 448);
        g.ad(0x00, 3);
        g.tag(3, 0, 2, {1, 5});
        g.vtx(100, 100, 0xFF00FF00); g.vtx(140, 100, 0xFF00FF00); g.vtx(100, 140, 0xFF00FF00);
        feed(g);
        auto px = readBack(fe, 100, 100, 40, 40);
        CHECK(px[5 * 40 + 5] == 0xFF00FF00);
        CHECK(px[35 * 40 + 35] == 0);
    }
    { // 3. textura CT32 4x4 enviada e desenhada 1:1 num sprite (UV)
        std::vector<uint32_t> tex(16);
        for (int i = 0; i < 16; ++i) tex[i] = 0xFF000000u | (i * 16) | ((15 - i) * 16) << 8;
        Gif g; setup(g, 640, 448);
        upload(g, 12000, 1, 4, 4, tex);                                             // bloco 12000: fora do frame (640x448 CT32 ocupa os blocos 0..4479)
        g.ad(0x3F, 0);                                                              // TEXFLUSH
        g.ad(0x06, uint64_t(12000) | uint64_t(1) << 14 | uint64_t(2) << 26 | uint64_t(2) << 30 | uint64_t(1) << 34 | uint64_t(1) << 35); // TEX0_1: CT32 4x4, tcc, decal
        g.ad(0x00, 6 | 16 | 256);                                                  // PRIM sprite + TME + FST (UV)
        g.tag(2, 0, 3, {1, 3, 5});
        g.vtxUV(200, 200, 0, 0); g.vtxUV(204, 204, 4, 4);
        feed(g);
        auto px = readBack(fe, 200, 200, 4, 4);
        int ok = 0; for (int i = 0; i < 16; ++i) ok += (px[i] == tex[i]);
        CHECK(ok == 16);
        if (ok != 16) for (int i = 0; i < 16; ++i) std::fprintf(stderr, "  %2d: %08x esperado %08x\n", i, px[i], tex[i]);
    }
    { // 4. mistura alfa: Cv = (Cs-Cd)*FIX/128 + Cd com FIX=0x40, sobre preto: branco vira ~127
        Gif g; setup(g, 640, 448);
        g.ad(0x42, 0ull | (1ull << 2) | (2ull << 4) | (1ull << 6) | (0x40ull << 32));
        g.ad(0x00, 6 | 64);                                                         // sprite + ABE
        g.tag(2, 0, 2, {1, 5});
        g.vtx(300, 300, 0xFFFFFFFF); g.vtx(310, 310, 0xFFFFFFFF);
        feed(g);
        auto px = readBack(fe, 300, 300, 2, 2);
        CHECK((px[0] & 255) >= 126 && (px[0] & 255) <= 128);
        if ((px[0] & 255) < 126 || (px[0] & 255) > 128) std::fprintf(stderr, "  mistura: %08x\n", px[0]);
    }
    { // 5. apresentação: dispfb1 aponta o frame 0; o vsync entrega a imagem
        int got = 0; uint32_t w = 0, h = 0;
        be.setFrameSink([&](const PresentationFrame &f) { ++got; w = f.width; h = f.height; });
        Gif g; setup(g, 640, 448); g.ad(0x00, 6); g.tag(2, 0, 2, {1, 5});
        g.vtx(0, 0, 0xFF0000FF); g.vtx(640, 448, 0xFF0000FF);
        feed(g);
        uint8_t priv[8192] = {};
        auto put = [&](uint32_t off, uint64_t v) { std::memcpy(priv + off, &v, 8); };
        put(0x0000, 1);                                                             // PMODE: EN1
        put(0x0070, 0 | (uint64_t(10) << 9));                                       // DISPFB1: fbp 0, fbw 10, CT32
        put(0x0080, (639ull << 32) | (447ull << 44));                               // DISPLAY1: DW, DH
        fe.privRegs(priv);
        fe.vsync(0);
        CHECK(got == 1 && w == 640 && h == 448);
        CHECK(be.lastFrame().pixels.size() >= 4 * 640u * 448u);
        if (!be.lastFrame().pixels.empty()) CHECK(be.lastFrame().pixels[0] == 0xFF);  // R do pixel (0,0)
    }
    std::printf("test_gsown_rr: %s\n", g_fail ? "FALHOU" : "ok");
    return g_fail != 0;
}
