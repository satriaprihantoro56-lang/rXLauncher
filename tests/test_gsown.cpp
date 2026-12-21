// Testes do GS mandiri (recomp/android/gsown): decodificação GIF, montagem de primitivas, divisão de lotes,
// uploads/downloads, tags cortadas entre chamadas e o leitor do stream sobre o anel de memória.
// Sintéticos: o que está certo é o contrato do manual do GS. Falta o golden com um dump real do jogo.
#include <cassert>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>
#include "hlgs_frontend.h"
#include "hlgs_ring.h"
#include "hlgs_null_backend.h"
#include "hlgs_tap.h"

using namespace hlgs;

static int g_fail = 0;
#define CHECK(c) do { if (!(c)) { std::fprintf(stderr, "FALHOU %s:%d  %s\n", __FILE__, __LINE__, #c); ++g_fail; } } while (0)

struct Rec : Backend
{
    struct Draw { DrawKind kind; PrimAttr attr; std::vector<Vertex> v; uint32_t prims; uint64_t alpha, frame; };
    std::vector<Draw> draws;
    std::vector<Transfer> ups, downs, copies;
    std::vector<uint8_t> uploaded;
    int endUps = 0, texFlush = 0, vs = 0;
    PrivRegs lastPriv;
    std::vector<uint8_t> downData;

    void draw(const DrawCall &c) override
    {
        draws.push_back({c.kind, c.attr, std::vector<Vertex>(c.verts, c.verts + c.vertexCount), c.primCount, c.ctx->alpha, c.ctx->frame});
    }
    void beginUpload(const Transfer &t) override { ups.push_back(t); }
    void upload(const uint8_t *d, uint32_t n) override { uploaded.insert(uploaded.end(), d, d + n); }
    void endUpload() override { ++endUps; }
    void localToLocal(const Transfer &t) override { copies.push_back(t); }
    void beginDownload(const Transfer &t) override { downs.push_back(t); }
    uint32_t download(uint8_t *dst, uint32_t max) override
    {
        const uint32_t n = std::min<uint32_t>(max, static_cast<uint32_t>(downData.size()));
        std::memcpy(dst, downData.data(), n);
        return n;
    }
    void textureFlush() override { ++texFlush; }
    void vsync(uint8_t, const PrivRegs &p) override { ++vs; lastPriv = p; }
};

// ---- montador de pacotes GIF
struct Gif
{
    std::vector<uint8_t> b;
    void dw(uint64_t v) { const uint8_t *p = reinterpret_cast<const uint8_t *>(&v); b.insert(b.end(), p, p + 8); }
    void qw(uint64_t lo, uint64_t hi) { dw(lo); dw(hi); }
    void tag(uint32_t nloop, unsigned flg, unsigned nreg, std::initializer_list<unsigned> regs, bool pre = false, uint64_t prim = 0)
    {
        uint64_t lo = nloop | (1ull << 15) | (uint64_t(pre) << 46) | (prim << 47) | (uint64_t(flg) << 58) | (uint64_t(nreg & 15) << 60);
        uint64_t hi = 0;
        unsigned i = 0;
        for (unsigned r : regs) hi |= uint64_t(r) << (4 * i++);
        qw(lo, hi);
    }
    void ad(uint8_t addr, uint64_t v) { tag(1, 0, 1, {14}); qw(v, addr); }
    // vértice PACKED: RGBAQ (r = i) + XYZ2 em (16*i, 16*i)
    void vtx(unsigned i, bool adc = false)
    {
        qw(i | (uint64_t(10 + i) << 32), (20 + i) | (uint64_t(255) << 32));
        qw(uint64_t(16 * i) | (uint64_t(16 * i) << 32), uint64_t(i) | (uint64_t(adc) << 47));
    }
    void vtxList(unsigned n, const std::initializer_list<unsigned> adcAt = {})
    {
        tag(n, 0, 2, {1, 5});
        for (unsigned i = 0; i < n; ++i)
        {
            bool adc = false;
            for (unsigned a : adcAt) adc |= (a == i);
            vtx(i, adc);
        }
    }
};

static std::vector<unsigned> reds(const Rec::Draw &d) { std::vector<unsigned> o; for (const Vertex &v : d.v) o.push_back(v.r); return o; }
static void feed(Frontend &fe, const Gif &g, uint8_t path = 3) { fe.path(path, g.b.data(), static_cast<uint32_t>(g.b.size())); }

static void testPrims()
{
    { // lista de triângulos
        Rec be; Frontend fe(be); Gif g;
        g.ad(reg::PRIM, 3); g.vtxList(6); feed(fe, g); fe.flush();
        CHECK(be.draws.size() == 1);
        CHECK(be.draws[0].kind == DrawKind::Triangle && be.draws[0].prims == 2 && be.draws[0].v.size() == 6);
        CHECK(be.draws[0].v[3].x == 3 * 16 && be.draws[0].v[3].r == 3 && be.draws[0].v[3].g == 13 && be.draws[0].v[3].b == 23);
        CHECK(be.draws[0].v[3].a == 255 && be.draws[0].v[3].z == 3);
    }
    { // tira
        Rec be; Frontend fe(be); Gif g;
        g.ad(reg::PRIM, 4); g.vtxList(5); feed(fe, g); fe.flush();
        CHECK(be.draws.size() == 1 && be.draws[0].prims == 3);
        CHECK((reds(be.draws[0]) == std::vector<unsigned>{0, 1, 2, 1, 2, 3, 2, 3, 4}));
    }
    { // leque
        Rec be; Frontend fe(be); Gif g;
        g.ad(reg::PRIM, 5); g.vtxList(5); feed(fe, g); fe.flush();
        CHECK((reds(be.draws[0]) == std::vector<unsigned>{0, 1, 2, 0, 2, 3, 0, 3, 4}));
    }
    { // sprite, linha, tira de linha, ponto
        Rec be; Frontend fe(be); Gif g;
        g.ad(reg::PRIM, 6); g.vtxList(4);  // 2 sprites
        g.ad(reg::PRIM, 1); g.vtxList(4);  // 2 linhas
        g.ad(reg::PRIM, 2); g.vtxList(4);  // 3 segmentos
        g.ad(reg::PRIM, 0); g.vtxList(3);  // 3 pontos
        feed(fe, g); fe.flush();
        CHECK(be.draws.size() == 4);
        CHECK(be.draws[0].kind == DrawKind::Sprite && be.draws[0].prims == 2);
        CHECK(be.draws[1].kind == DrawKind::Line && be.draws[1].prims == 2);
        CHECK(be.draws[2].kind == DrawKind::Line && be.draws[2].prims == 3);
        CHECK((reds(be.draws[2]) == std::vector<unsigned>{0, 1, 1, 2, 2, 3}));
        CHECK(be.draws[3].kind == DrawKind::Point && be.draws[3].prims == 3);
    }
    { // ADC: o vértice não desenha mas entra na fila
        Rec be; Frontend fe(be); Gif g;
        g.ad(reg::PRIM, 4); g.vtxList(5, {3}); feed(fe, g); fe.flush();
        CHECK((reds(be.draws[0]) == std::vector<unsigned>{0, 1, 2, 2, 3, 4}));
    }
    { // XYZ3 nunca desenha
        Rec be; Frontend fe(be); Gif g;
        g.ad(reg::PRIM, 3);
        g.tag(3, 0, 1, {13}); for (unsigned i = 0; i < 3; ++i) g.qw(i | (uint64_t(i) << 32), 0);
        feed(fe, g); fe.flush();
        CHECK(be.draws.empty());
    }
    { // PRE na tag escreve o PRIM
        Rec be; Frontend fe(be); Gif g;
        g.tag(3, 0, 2, {1, 5}, true, 3 | (1u << 6)); // triângulo, ABE
        for (unsigned i = 0; i < 3; ++i) g.vtx(i);
        feed(fe, g); fe.flush();
        CHECK(be.draws.size() == 1 && be.draws[0].attr.abe && !be.draws[0].attr.tme);
    }
    { // XYZF2 (F e Z de 24 bits) e FOG
        Rec be; Frontend fe(be); Gif g;
        g.ad(reg::PRIM, 0);
        g.tag(1, 0, 1, {4});
        g.qw(uint64_t(32) | (uint64_t(48) << 32), (uint64_t(0xABCDEF) << 4) | (uint64_t(0x77) << 36));
        feed(fe, g); fe.flush();
        CHECK(be.draws.size() == 1 && be.draws[0].v[0].z == 0xABCDEF && be.draws[0].v[0].fog == 0x77 && be.draws[0].v[0].y == 48);
    }
    { // ST (PACKED) leva o Q para o RGBAQ seguinte; UV
        Rec be; Frontend fe(be); Gif g;
        g.ad(reg::PRIM, 0);
        g.tag(1, 0, 4, {2, 1, 3, 5});
        const float s = 0.25f, t = 0.75f, q = 2.0f;
        uint32_t su, tu, qu; std::memcpy(&su, &s, 4); std::memcpy(&tu, &t, 4); std::memcpy(&qu, &q, 4);
        g.qw(su | (uint64_t(tu) << 32), qu);
        g.qw(1, 2);
        g.qw(100 | (uint64_t(200) << 32), 0);
        g.qw(0, 0);
        feed(fe, g); fe.flush();
        const Vertex &v = be.draws[0].v[0];
        CHECK(v.s == 0.25f && v.t == 0.75f && v.q == 2.0f && v.u == 100 && v.v == 200);
    }
}

static void testStateSplit()
{
    Rec be; Frontend fe(be); Gif g;
    g.ad(reg::PRIM, 3); g.vtxList(3);
    g.ad(reg::ALPHA_1, 0x44);        // muda o estado: parte o lote
    g.vtxList(3);
    g.ad(reg::ALPHA_1, 0x44);        // mesmo valor: não parte
    g.vtxList(3);
    g.ad(reg::FRAME_1, 0x00080000 | 5);
    g.vtxList(3);
    feed(fe, g); fe.flush();
    CHECK(be.draws.size() == 3);
    CHECK(be.draws[0].alpha == 0 && be.draws[1].alpha == 0x44 && be.draws[1].v.size() == 6 && be.draws[2].frame == (0x00080000u | 5));
}

static void testReglist()
{
    Rec be; Frontend fe(be); Gif g;
    g.ad(reg::PRIM, 3);
    g.ad(reg::RGBAQ, 0x80402010ull);
    g.tag(3, 1, 1, {5});             // 3 dwords: o 4º dword é preenchimento
    g.qw(0x00100010ull, 0x00200020ull);
    g.qw(0x00300030ull, 0xDEADBEEFull);
    g.ad(reg::FRAME_1, 9);           // tem de ser lido como tag, não como lixo do preenchimento
    feed(fe, g); fe.flush();
    CHECK(be.draws.size() == 1 && be.draws[0].v.size() == 3);
    CHECK(be.draws[0].v[1].x == 0x20 && be.draws[0].v[2].y == 0x30 && be.draws[0].v[0].r == 0x10 && be.draws[0].v[0].a == 0x80);
    CHECK(fe.env().ctx[0].frame == 9);
}

static void testChunked()
{
    Gif g;
    g.ad(reg::PRIM, 4); g.vtxList(7); g.ad(reg::ALPHA_1, 7); g.vtxList(5);
    Rec whole; { Frontend fe(whole); feed(fe, g); fe.flush(); }
    for (size_t step : {1u, 5u, 7u, 16u, 17u, 100u})
    {
        Rec be; Frontend fe(be);
        for (size_t off = 0; off < g.b.size(); off += step)
            fe.path(2, g.b.data() + off, static_cast<uint32_t>(std::min(step, g.b.size() - off)));
        fe.flush();
        CHECK(be.draws.size() == whole.draws.size());
        for (size_t i = 0; i < be.draws.size() && i < whole.draws.size(); ++i)
            CHECK(reds(be.draws[i]) == reds(whole.draws[i]));
    }
    // uma tag aberta num caminho não atrapalha outro
    Rec be; Frontend fe(be); Gif a, b;
    a.ad(reg::PRIM, 3); a.tag(3, 0, 2, {1, 5}); a.vtx(0); a.vtx(1);
    b.ad(reg::ALPHA_1, 3);
    Gif c; c.vtx(2);
    feed(fe, a, 1); feed(fe, b, 2); feed(fe, c, 1); fe.flush();
    CHECK(be.draws.size() == 1 && be.draws[0].v.size() == 3 && fe.env().ctx[0].alpha == 3);
}

static void testTransfers()
{
    { // host -> local, CT32 4x4 = 64 bytes
        Rec be; Frontend fe(be); Gif g;
        g.ad(reg::BITBLTBUF, (uint64_t(0x40) << 32) | (uint64_t(2) << 48) | (uint64_t(0) << 56));
        g.ad(reg::TRXPOS, uint64_t(8) | (uint64_t(4) << 16) | (uint64_t(3) << 32) | (uint64_t(5) << 48));
        g.ad(reg::TRXREG, 4 | (uint64_t(4) << 32));
        g.ad(reg::TRXDIR, 0);
        g.tag(4, 2, 0, {});
        for (int i = 0; i < 4; ++i) g.qw(0x1111111111111111ull * (i + 1), 0x1111111111111111ull * (i + 1));
        g.ad(reg::FRAME_1, 1);
        feed(fe, g);
        CHECK(be.ups.size() == 1 && be.ups[0].dbp == 0x40 && be.ups[0].dbw == 2 && be.ups[0].rrw == 4 && be.ups[0].dsax == 3 && be.ups[0].dsay == 5);
        CHECK(be.ups[0].bytes == 64 && be.uploaded.size() == 64 && be.endUps == 1);
        CHECK(be.uploaded[0] == 0x11 && be.uploaded[63] == 0x44);
    }
    { // CT24 3x3 = 27 bytes em 2 qwords: o preenchimento não chega ao backend
        Rec be; Frontend fe(be); Gif g;
        g.ad(reg::BITBLTBUF, uint64_t(1) << 56);
        g.ad(reg::TRXREG, 3 | (uint64_t(3) << 32));
        g.ad(reg::TRXDIR, 0);
        g.tag(2, 2, 0, {});
        g.qw(~0ull, ~0ull); g.qw(~0ull, ~0ull);
        feed(fe, g);
        CHECK(be.uploaded.size() == 27 && be.endUps == 1 && fe.stats().imageDropped == 5);
    }
    { // T4 5x3 = 8 bytes (15 nibbles arredondados para cima), via HWREG
        Rec be; Frontend fe(be); Gif g;
        g.ad(reg::BITBLTBUF, uint64_t(0x14) << 56);
        g.ad(reg::TRXREG, 5 | (uint64_t(3) << 32));
        g.ad(reg::TRXDIR, 0);
        g.ad(reg::HWREG, 0x0123456789ABCDEFull);
        feed(fe, g);
        CHECK(be.ups.size() == 1 && be.ups[0].bytes == 8 && be.uploaded.size() == 8 && be.endUps == 1);
    }
    { // upload cortado em dois pacotes Transfer (IMAGE continua no próximo)
        Rec be; Frontend fe(be); Gif a, b;
        a.ad(reg::TRXREG, 4 | (uint64_t(4) << 32)); a.ad(reg::TRXDIR, 0); a.tag(4, 2, 0, {}); a.qw(1, 1); a.qw(2, 2);
        b.qw(3, 3); b.qw(4, 4);
        feed(fe, a, 3); CHECK(be.endUps == 0 && be.uploaded.size() == 32);
        feed(fe, b, 3); CHECK(be.endUps == 1 && be.uploaded.size() == 64);
    }
    { // upload sem TRXDIR ativo é descartado; TRXDIR=3 também
        Rec be; Frontend fe(be); Gif g;
        g.tag(1, 2, 0, {}); g.qw(1, 1);
        feed(fe, g);
        CHECK(be.uploaded.empty() && fe.stats().imageDropped == 16);
    }
    { // local -> host e ReadFIFO2
        Rec be; Frontend fe(be); Gif g;
        be.downData = {1, 2, 3, 4, 5, 6, 7, 8};
        g.ad(reg::BITBLTBUF, uint64_t(0x80) | (uint64_t(1) << 16));
        g.ad(reg::TRXREG, 2 | (uint64_t(2) << 32));
        g.ad(reg::TRXDIR, 1);
        feed(fe, g);
        CHECK(be.downs.size() == 1 && be.downs[0].sbp == 0x80 && be.downs[0].bytes == 16);
        uint8_t out[32];
        std::memset(out, 0xAA, sizeof(out));
        CHECK(fe.readFifo(2, out) == 32 && out[7] == 8 && out[8] == 0 && out[31] == 0);
    }
    { // local -> local e TEXFLUSH
        Rec be; Frontend fe(be); Gif g;
        g.ad(reg::TRXREG, 8 | (uint64_t(8) << 32)); g.ad(reg::TRXDIR, 2); g.ad(reg::TEXFLUSH, 0);
        feed(fe, g);
        CHECK(be.copies.size() == 1 && be.texFlush == 1);
    }
    { // o desenho pendente sai antes do upload que pode mexer no que ele lê
        Rec be; Frontend fe(be); Gif g;
        g.ad(reg::PRIM, 3); g.vtxList(3);
        g.ad(reg::TRXREG, 1 | (uint64_t(1) << 32)); g.ad(reg::TRXDIR, 0);
        feed(fe, g);
        CHECK(be.draws.size() == 1 && be.ups.size() == 1);
    }
}

static void testPrivAndVsync()
{
    Rec be; Frontend fe(be);
    std::vector<uint8_t> raw(8192, 0);
    const uint64_t pmode = 3, dispfb1 = 0x1234, display1 = 0x5678;
    std::memcpy(&raw[0x00], &pmode, 8); std::memcpy(&raw[0x70], &dispfb1, 8); std::memcpy(&raw[0x80], &display1, 8);
    fe.privRegs(raw.data());
    fe.vsync(1);
    CHECK(be.vs == 1 && be.lastPriv.en1() && be.lastPriv.en2() && be.lastPriv.dispfb1 == 0x1234 && be.lastPriv.display1 == 0x5678);
}

// ---- anel de memória + leitor do stream
struct FakeRing
{
    ps2live::RingHeader *h;
    explicit FakeRing(uint64_t cap)
    {
        const uint64_t size = ps2live::mappingSize(cap);
        h = static_cast<ps2live::RingHeader *>(std::aligned_alloc(64, (size + 63) & ~63ull));
        std::memset(h, 0, size);
        h->magic = ps2live::kMagic; h->version = ps2live::kVersion; h->capacity = cap; h->producerAlive = 1;
    }
    ~FakeRing() { std::free(h); }
    void write(const std::vector<uint8_t> &bytes)
    {
        uint8_t *data = ps2live::ringData(h);
        uint64_t pos = static_cast<uint64_t>(h->writePos);
        for (uint8_t b : bytes) data[pos++ % h->capacity] = b;
        __atomic_store_n(&h->writePos, static_cast<int64_t>(pos), __ATOMIC_RELEASE);
    }
};
static void put32(std::vector<uint8_t> &v, uint32_t x) { const uint8_t *p = reinterpret_cast<const uint8_t *>(&x); v.insert(v.end(), p, p + 4); }

static void testStream()
{
    FakeRing ring(1 << 16);
    SurveyBackend be; // sem [survey] impresso nesta rodada
    be.reportEvery = 1u << 30;
    Frontend fe(be);
    hlgs::RingSource src(ring.h);
    std::vector<std::vector<uint8_t>> readbacks;
    Stream st(src, fe, [&](const uint8_t *d, uint32_t n) { readbacks.emplace_back(d, d + n); });

    CHECK(!st.readHeader()); // nada ainda
    { // cabeçalho "simples": crc, tamanho do estado (16), estado, 8 KB de registradores
        std::vector<uint8_t> h; put32(h, 0x1234); put32(h, 16); h.resize(8 + 16, 0);
        std::vector<uint8_t> regs(8192, 0); const uint64_t pm = 1; std::memcpy(regs.data(), &pm, 8);
        h.insert(h.end(), regs.begin(), regs.end());
        ring.write(std::vector<uint8_t>(h.begin(), h.begin() + 100)); // chega em pedaços
        CHECK(!st.readHeader());
        ring.write(std::vector<uint8_t>(h.begin() + 100, h.end()));
        CHECK(st.readHeader());
    }
    { // cabeçalho com crc 0xFFFFFFFF: tamanho do cabeçalho, depois o do estado em +4 do cabeçalho
        FakeRing r2(1 << 15); Frontend fe2(be); hlgs::RingSource s2(r2.h);
        Stream st2(s2, fe2, nullptr);
        std::vector<uint8_t> h; put32(h, 0xFFFFFFFFu); put32(h, 12); put32(h, 0); put32(h, 24); put32(h, 0);
        h.resize(8 + 12 + 24, 0); h.resize(h.size() + 8192, 0);
        r2.write(h);
        CHECK(st2.readHeader() && s2.available() == 0);
    }

    // 3000 voltas de (triângulo + vsync): o anel dá várias voltas e cada vsync fecha um lote
    uint64_t sent = 0;
    for (int i = 0; i < 3000; ++i)
    {
        Gif g; g.ad(reg::PRIM, 3); g.vtxList(3);
        std::vector<uint8_t> pk; pk.push_back(0); pk.push_back(3); put32(pk, static_cast<uint32_t>(g.b.size()));
        pk.insert(pk.end(), g.b.begin(), g.b.end());
        pk.push_back(1); pk.push_back(i & 1);
        ring.write(pk);
        CHECK(st.step() == Stream::Result::Packet);
        CHECK(st.step() == Stream::Result::Packet);
        sent += 2;
    }
    CHECK(be.draws == 3000 && be.vsyncs == 3000 && st.packets() == sent);
    CHECK(ring.h->writePos > static_cast<int64_t>(ring.h->capacity) * 2);

    { // Registers e ReadFIFO2
        std::vector<uint8_t> pk; pk.push_back(3); pk.resize(1 + 8192, 0);
        pk.push_back(2); put32(pk, 3);
        ring.write(pk);
        CHECK(st.step() == Stream::Result::Packet && st.step() == Stream::Result::Packet);
        CHECK(readbacks.size() == 1 && readbacks[0].size() == 48);
    }
    { // pacote desconhecido; pedido de parada
        ring.write({0x7F});
        CHECK(st.step() == Stream::Result::Error);
        ring.h->readPos = ring.h->readPos + 1;
        src.requestQuit();
        CHECK(st.step() == Stream::Result::Quit);
    }
    { // pacote incompleto: Idle, e termina quando o resto chega
        FakeRing r3(1 << 12); Frontend fe3(be); hlgs::RingSource s3(r3.h); Stream st3(s3, fe3, nullptr);
        std::vector<uint8_t> pk; pk.push_back(0); pk.push_back(1); put32(pk, 32); pk.resize(6 + 16, 0);
        r3.write(pk);
        CHECK(st3.step() == Stream::Result::Idle);
        r3.write(std::vector<uint8_t>(16, 0));
        CHECK(st3.step() == Stream::Result::Packet);
    }
}

static void testSurvey()
{
    SurveyBackend be; Frontend fe(be); Gif g;
    char *buf = nullptr; size_t len = 0;
    be.out = open_memstream(&buf, &len); be.reportEvery = 1;
    g.ad(reg::FRAME_1, 0x20 | (uint64_t(10) << 16)); g.ad(reg::PRIM, 3 | (1u << 4)); g.ad(reg::TEX0_1, uint64_t(0x13) << 20);
    g.vtxList(9);
    feed(fe, g); fe.vsync(0);
    std::fclose(be.out);
    CHECK(len > 0 && std::strstr(buf, "[survey] v1 fbp=20 fbw=10") && std::strstr(buf, "tme=1 tpsm=13") && std::strstr(buf, "n=9"));
    std::free(buf);
}

static void testObserver()
{
    Rec be; Frontend fe(be); Gif g;
    struct K { uint64_t frame, test, tex0, prim; };
    std::vector<K> ks;
    fe.setKickObserver([&](uint64_t f, uint64_t t, uint64_t x, uint64_t p) { ks.push_back({f, t, x, p}); });
    g.ad(reg::FRAME_1, 0x11); g.ad(reg::FRAME_2, 0x22); g.ad(reg::TEST_2, 0x5); g.ad(reg::TEX0_2, 0x9);
    g.ad(reg::PRIM, 4 | (1u << 9));          // contexto 2
    g.vtxList(5, {3});                       // o ADC conta como escrita em XYZ2
    g.tag(2, 0, 1, {13}); g.qw(1, 0); g.qw(2, 0); // XYZ3 não conta
    g.ad(reg::XYZ2, 0x00100010);              // por A+D conta
    feed(fe, g); fe.flush();
    CHECK(ks.size() == 6);
    CHECK(ks[0].frame == 0x22 && ks[0].test == 5 && ks[0].tex0 == 9 && (ks[0].prim & 7) == 4);
}

static void testTap()
{
    char *buf = nullptr; size_t len = 0;
    std::FILE *f = open_memstream(&buf, &len);
    {
        Tap tap(f, 4);
        std::vector<uint8_t> regs(8192, 0);
        tap.header(regs.data());
        Gif g;
        g.ad(reg::FRAME_1, 0x20 | (uint64_t(10) << 16)); g.ad(reg::PRIM, 3); g.vtxList(6); g.ad(0x7F, 1);
        for (int v = 0; v < 4; ++v)
        {
            tap.transfer(3, g.b.data(), static_cast<uint32_t>(g.b.size()), false);
            tap.vsync(0, false);
        }
        // a cena nativa ligada: o [gsown] por estado não sai, o stats sim
        for (int v = 0; v < 4; ++v)
        {
            tap.transfer(3, g.b.data(), static_cast<uint32_t>(g.b.size()), true);
            tap.vsync(0, true);
        }
        CHECK(tap.vsyncs() == 8 && tap.stats().kicks > 0);
    }
    std::fclose(f);
    int survey = 0, stats = 0, unknown = 0;
    const std::string text(buf, len);
    for (size_t at = 0; (at = text.find("[gsown] v4 ", at)) != std::string::npos; ++at) ++survey;
    for (size_t at = 0; (at = text.find("[gsown-stats]", at)) != std::string::npos; ++at) ++stats;
    for (size_t at = 0; (at = text.find("register 0x7F", at)) != std::string::npos; ++at) ++unknown;
    CHECK(survey == 1 && stats == 2 && unknown == 1);
    CHECK(text.find("fbp=20 fbw=10") != std::string::npos && text.find("n=24") != std::string::npos); // 4 vsyncs x 6 vértices
    CHECK(text.find("[gsown] v8 ") == std::string::npos);
    std::free(buf);
}

int main()
{
    testPrims();
    testStateSplit();
    testReglist();
    testChunked();
    testTransfers();
    testPrivAndVsync();
    testStream();
    testSurvey();
    testObserver();
    testTap();
    if (g_fail) { std::fprintf(stderr, "%d falha(s)\n", g_fail); return 1; }
    std::puts("test_gsown: ok");
    return 0;
}
