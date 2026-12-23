#include "hlgs_rr_backend.h"
#include "hlgs_regs.h"
#include <algorithm>
#include <chrono>
#if defined(__ANDROID__)
#include <android/log.h>
#include <cstdio>
#define RR_LOGI(...) do { __android_log_print(ANDROID_LOG_INFO, "HLGS", __VA_ARGS__); std::fprintf(stderr, "I/HLGS: " __VA_ARGS__); std::fputc('\n', stderr); std::fflush(stderr); } while (0)
#define RR_LOGW(...) do { __android_log_print(ANDROID_LOG_WARN, "HLGS", __VA_ARGS__); std::fprintf(stderr, "W/HLGS: " __VA_ARGS__); std::fputc('\n', stderr); std::fflush(stderr); } while (0)
#else
#include <cstdio>
#define RR_LOGI(...) do { std::fprintf(stderr, "I/HLGS: " __VA_ARGS__); std::fputc('\n', stderr); } while (0)
#define RR_LOGW(...) do { std::fprintf(stderr, "W/HLGS: " __VA_ARGS__); std::fputc('\n', stderr); } while (0)
#endif

namespace hlgs
{
    namespace
    {
        constexpr uint32_t kVramBytes = 4u * 1024u * 1024u;

        GSFrameReg decodeFrame(uint64_t f)
        {
            GSFrameReg r;
            r.fbp = static_cast<uint32_t>(bits(f, 0, 9));
            r.fbw = static_cast<uint32_t>(bits(f, 16, 6));
            r.psm = static_cast<uint8_t>(bits(f, 24, 6));
            r.fbmsk = static_cast<uint32_t>(bits(f, 32, 32));
            return r;
        }

        GSPrimType primType(DrawKind k)
        {
            switch (k)
            {
            case DrawKind::Point: return GS_PRIM_POINT;
            case DrawKind::Line: return GS_PRIM_LINE;
            case DrawKind::Sprite: return GS_PRIM_SPRITE;
            default: return GS_PRIM_TRIANGLE;
            }
        }

        uint32_t verticesPerPrim(DrawKind k)
        {
            switch (k)
            {
            case DrawKind::Point: return 1;
            case DrawKind::Line: case DrawKind::Sprite: return 2;
            default: return 3;
            }
        }

        GSVertex decodeVertex(const Vertex &v)
        {
            GSVertex o;
            o.x = static_cast<float>(v.x) / 16.0f;   // 12.4 -> pixels; o XYOFFSET quem tira é o backend
            o.y = static_cast<float>(v.y) / 16.0f;
            o.z = static_cast<double>(v.z);
            o.r = v.r; o.g = v.g; o.b = v.b; o.a = v.a;
            o.q = v.q; o.s = v.s; o.t = v.t;
            o.u = v.u; o.v = v.v;                    // 12.4 cru, como o backend espera
            o.fog = v.fog;
            return o;
        }
    } // namespace

    GSContext RrBackend::decodeContext(const Context &c)
    {
        GSContext o;
        o.frame = decodeFrame(c.frame);
        o.scissor.x0 = static_cast<uint16_t>(bits(c.scissor, 0, 11));
        o.scissor.x1 = static_cast<uint16_t>(bits(c.scissor, 16, 11));
        o.scissor.y0 = static_cast<uint16_t>(bits(c.scissor, 32, 11));
        o.scissor.y1 = static_cast<uint16_t>(bits(c.scissor, 48, 11));

        GSTex0Reg &t = o.tex0;
        t.tbp0 = static_cast<uint32_t>(bits(c.tex0, 0, 14));
        t.tbw = static_cast<uint8_t>(bits(c.tex0, 14, 6));
        t.psm = static_cast<uint8_t>(bits(c.tex0, 20, 6));
        t.tw = static_cast<uint8_t>(bits(c.tex0, 26, 4));
        t.th = static_cast<uint8_t>(bits(c.tex0, 30, 4));
        t.tcc = static_cast<uint8_t>(bits(c.tex0, 34, 1));
        t.tfx = static_cast<uint8_t>(bits(c.tex0, 35, 2));
        t.cbp = static_cast<uint32_t>(bits(c.tex0, 37, 14));
        t.cpsm = static_cast<uint8_t>(bits(c.tex0, 51, 4));
        t.csm = static_cast<uint8_t>(bits(c.tex0, 55, 1));
        t.csa = static_cast<uint8_t>(bits(c.tex0, 56, 5));
        t.cld = static_cast<uint8_t>(bits(c.tex0, 61, 3));

        o.xyoffset.ofx = static_cast<uint16_t>(bits(c.xyoffset, 0, 16));
        o.xyoffset.ofy = static_cast<uint16_t>(bits(c.xyoffset, 32, 16));
        o.zbuf.zbp = static_cast<uint32_t>(bits(c.zbuf, 0, 9));
        o.zbuf.psm = static_cast<uint8_t>(bits(c.zbuf, 24, 4) | 0x30u);   // Z32/Z24/Z16/Z16S = 0x30 | n
        o.zbuf.zmask = bits(c.zbuf, 32, 1) != 0;
        o.tex1 = c.tex1;
        o.miptbp1 = c.miptbp1;
        o.miptbp2 = c.miptbp2;
        o.clamp = c.clamp;
        o.alpha = c.alpha;
        o.test = c.test;
        o.fba = c.fba;
        return o;
    }

    GSDrawState RrBackend::decodeState(const DrawCall &call)
    {
        GSDrawState s;
        s.context = decodeContext(*call.ctx);
        GSPrimReg &p = s.prim;
        p.type = primType(call.kind);
        p.iip = call.attr.iip; p.tme = call.attr.tme; p.fge = call.attr.fge; p.abe = call.attr.abe;
        p.aa1 = call.attr.aa1; p.fst = call.attr.fst; p.ctxt = call.attr.ctxt; p.fix = call.attr.fix;

        const Env &e = *call.env;
        s.texa.ta0 = static_cast<uint8_t>(bits(e.texa, 0, 8));
        s.texa.aem = bits(e.texa, 15, 1) != 0;
        s.texa.ta1 = static_cast<uint8_t>(bits(e.texa, 32, 8));
        s.texclut.cbw = static_cast<uint8_t>(bits(e.texclut, 0, 6));
        s.texclut.cou = static_cast<uint8_t>(bits(e.texclut, 6, 6));
        s.texclut.cov = static_cast<uint16_t>(bits(e.texclut, 12, 10));
        s.pabe = (e.pabe & 1u) != 0;
        s.scanmsk = e.scanmsk;
        s.dimx = e.dimx;
        s.dthe = e.dthe;
        s.colclamp = e.colclamp;
        s.fogR = static_cast<uint8_t>(bits(e.fogcol, 0, 8));
        s.fogG = static_cast<uint8_t>(bits(e.fogcol, 8, 8));
        s.fogB = static_cast<uint8_t>(bits(e.fogcol, 16, 8));

        const GSTex0Reg &t = s.context.tex0;
        s.textureWidth = static_cast<uint16_t>(1u << std::min<uint32_t>(t.tw, 10u));
        s.textureHeight = static_cast<uint16_t>(1u << std::min<uint32_t>(t.th, 10u));
        const uint64_t tex1 = s.context.tex1;
        const uint32_t mmag = static_cast<uint32_t>(bits(tex1, 5, 1));
        const uint32_t mmin = static_cast<uint32_t>(bits(tex1, 6, 3));
        s.linearFilter = mmag != 0u || mmin == 1u || (mmin & 0x4u) != 0u;   // mesma regra do front-end do Rumble
        return s;
    }

    GSTransferCommand RrBackend::decodeTransfer(const Transfer &t, uint32_t direction)
    {
        GSTransferCommand c;
        c.bitbltbuf.sbp = t.sbp; c.bitbltbuf.sbw = static_cast<uint8_t>(t.sbw); c.bitbltbuf.spsm = static_cast<uint8_t>(t.spsm);
        c.bitbltbuf.dbp = t.dbp; c.bitbltbuf.dbw = static_cast<uint8_t>(t.dbw); c.bitbltbuf.dpsm = static_cast<uint8_t>(t.dpsm);
        c.trxpos.ssax = static_cast<uint16_t>(t.ssax); c.trxpos.ssay = static_cast<uint16_t>(t.ssay);
        c.trxpos.dsax = static_cast<uint16_t>(t.dsax); c.trxpos.dsay = static_cast<uint16_t>(t.dsay);
        c.trxpos.dir = static_cast<uint8_t>(t.dir);
        c.trxreg.rrw = static_cast<uint16_t>(t.rrw); c.trxreg.rrh = static_cast<uint16_t>(t.rrh);
        c.direction = direction;
        return c;
    }

    RrBackend::RrBackend(std::unique_ptr<GSRasterBackend> raster)
        : m_raster(std::move(raster)), m_vram(kVramBytes, 0)
    {
        if (!m_raster) return;
        auto t0 = std::chrono::steady_clock::now();
        RR_LOGI("rr: calling Initialize(%u bytes)...", kVramBytes);
        m_raster->Initialize(m_vram.data(), kVramBytes);
        auto t1 = std::chrono::steady_clock::now();
        RR_LOGI("rr: Initialize done in %.1f ms; calling Reset()...",
                std::chrono::duration<double, std::milli>(t1 - t0).count());
        m_raster->Reset();
        auto t2 = std::chrono::steady_clock::now();
        RR_LOGI("rr: Reset done in %.1f ms",
                std::chrono::duration<double, std::milli>(t2 - t1).count());
    }

    RrBackend::~RrBackend()
    {
        if (m_raster) { m_raster->Flush(); m_raster->Sync(GSSyncReason::Reset); }
    }

    void RrBackend::draw(const DrawCall &call)
    {
        if (!m_raster || !call.verts || call.primCount == 0 || !call.ctx || !call.env) return;
        const uint32_t per = verticesPerPrim(call.kind);
        GSPrimitiveBatch batch;
        batch.state = decodeState(call);          // o estado vale para o lote todo; só os vértices mudam
        batch.vertexCount = static_cast<uint8_t>(per);
        m_lastFrames[call.attr.ctxt ? 1 : 0] = batch.state.context.frame;
        if (m_prims == 0) RR_LOGI("rr: first draw (kind=%d count=%u)", static_cast<int>(call.kind), call.primCount);
        for (uint32_t p = 0; p < call.primCount; ++p)
        {
            const Vertex *src = call.verts + static_cast<size_t>(p) * per;
            for (uint32_t i = 0; i < per; ++i) batch.vertices[i] = decodeVertex(src[i]);
            m_raster->Submit(batch);
            ++m_prims;
        }
    }

    void RrBackend::beginUpload(const Transfer &t) { if (m_raster) m_raster->BeginTransfer(decodeTransfer(t, 0)); }
    void RrBackend::upload(const uint8_t *data, uint32_t size) { if (m_raster) m_raster->UploadImage(data, size); }
    void RrBackend::endUpload() { if (m_raster) m_raster->Flush(); }
    void RrBackend::localToLocal(const Transfer &t) { if (m_raster) m_raster->BeginTransfer(decodeTransfer(t, 2)); }

    void RrBackend::beginDownload(const Transfer &t)
    {
        if (!m_raster) return;
        m_raster->Sync(GSSyncReason::LocalToHost);   // o que o jogo lê precisa ver tudo o que já foi desenhado
        m_raster->BeginTransfer(decodeTransfer(t, 1));
    }

    uint32_t RrBackend::download(uint8_t *dst, uint32_t maxBytes) { return m_raster ? m_raster->ConsumeLocalToHostBytes(dst, maxBytes) : 0; }
    void RrBackend::textureFlush() { if (m_raster) m_raster->TextureFlush(); }
    void RrBackend::flush() { if (m_raster) m_raster->Flush(); }

    void RrBackend::vsync(uint8_t, const PrivRegs &priv)
    {
        if (!m_raster) return;
        m_privLast = priv;
        ++m_vsyncTick;

        const bool en1 = (priv.pmode & 1u) != 0;
        const bool en2 = (priv.pmode & 2u) != 0;
        const uint64_t dispfb = en1 ? priv.dispfb1 : priv.dispfb2;
        const uint64_t display = en1 ? priv.display1 : priv.display2;
        const uint32_t fbp = static_cast<uint32_t>(dispfb & 511u);
        const uint32_t fbw = static_cast<uint32_t>((dispfb >> 9) & 63u);
        const uint32_t psm = static_cast<uint32_t>((dispfb >> 15) & 31u);

        // Guard against calling Present() before display output is configured:
        // When fbw==0 or psm is not CT32/CT24, GSHwBackend::PresentFrame falls back to
        // cpu.Present(r), which crosses the PS2Recomp vs Rumble-Racing GSCpuBackend ABI boundary
        // and can SIGSEGV with null pointer dereference (x0=0).
        if ((!en1 && !en2) || fbw == 0 || (psm != GS_PSM_CT32 && psm != GS_PSM_CT24))
        {
            if (m_vsyncTick <= 5 || m_vsyncTick % 120 == 0)
            {
                RR_LOGW("rr: vsync #%llu skipped (pmode=0x%llx fbp=%u fbw=%u psm=%u prims=%llu)",
                        static_cast<unsigned long long>(m_vsyncTick),
                        static_cast<unsigned long long>(priv.pmode),
                        fbp, fbw, psm,
                        static_cast<unsigned long long>(m_prims));
            }
            return;
        }

        if (m_vsyncTick <= 5 || m_vsyncTick % 60 == 0)
        {
            const uint32_t mag = static_cast<uint32_t>((display >> 23) & 15u);
            const uint32_t dw = (static_cast<uint32_t>((display >> 32) & 4095u) + 1u) / (mag + 1u);
            const uint32_t dh = static_cast<uint32_t>((display >> 44) & 2047u) + 1u;
            RR_LOGI("rr: calling Present #%llu prims=%llu pmode=0x%llx fbp=%u fbw=%u psm=%u disp=%ux%u",
                    static_cast<unsigned long long>(m_vsyncTick),
                    static_cast<unsigned long long>(m_prims),
                    static_cast<unsigned long long>(priv.pmode),
                    fbp, fbw, psm, dw, dh);
        }

        GSPresentationRequest rq;
        rq.pmode = priv.pmode; rq.smode2 = priv.smode2;
        rq.dispfb1 = priv.dispfb1; rq.display1 = priv.display1;
        rq.dispfb2 = priv.dispfb2; rq.display2 = priv.display2;
        rq.bgcolor = priv.bgcolor;
        rq.vsyncTick = m_vsyncTick;
        rq.contextFrames[0] = m_lastFrames[0];
        rq.contextFrames[1] = m_lastFrames[1];
        PresentationFrame f = m_raster->Present(rq);
        if (m_vsyncTick <= 5 || m_vsyncTick % 60 == 0)
        {
            RR_LOGI("rr: vsync #%llu prims=%llu pending=%d valid=%d %dx%d",
                    static_cast<unsigned long long>(m_vsyncTick),
                    static_cast<unsigned long long>(m_prims),
                    f.pending ? 1 : 0,
                    static_cast<bool>(f) ? 1 : 0,
                    f.width, f.height);
        }
        if (f.pending) return;                       // ainda sem imagem nova: a tela mantém a anterior
        if (m_sink && static_cast<bool>(f)) m_sink(f);
        m_last = std::move(f);
    }
} // namespace hlgs
