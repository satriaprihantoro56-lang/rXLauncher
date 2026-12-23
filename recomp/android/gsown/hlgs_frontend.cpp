#include "hlgs_frontend.h"

#include <algorithm>
#include <cstring>

namespace hlgs
{
    namespace
    {
        PrimAttr attrFrom(uint64_t v)
        {
            PrimAttr a;
            a.iip = bits(v, 3, 1); a.tme = bits(v, 4, 1); a.fge = bits(v, 5, 1); a.abe = bits(v, 6, 1);
            a.aa1 = bits(v, 7, 1); a.fst = bits(v, 8, 1); a.ctxt = bits(v, 9, 1); a.fix = bits(v, 10, 1);
            return a;
        }
        float asFloat(uint32_t u) { float f; std::memcpy(&f, &u, 4); return f; }
        uint32_t vertsPer(DrawKind k)
        {
            switch (k)
            {
            case DrawKind::Point: return 1;
            case DrawKind::Line: return 2;
            case DrawKind::Triangle: return 3;
            case DrawKind::Sprite: return 2;
            }
            return 1;
        }
        constexpr size_t kMaxPending = 1u << 16; // vértices; passando disso o lote sai (mesmo estado, só partido)
    } // namespace

    Frontend::Frontend(Backend &backend) : m_be(backend) {}

    // ---------------------------------------------------------------- GIF

    void Frontend::path(uint8_t p, const uint8_t *d, uint32_t n)
    {
        PathState &s = m_paths[p & 3u];
        if (s.carryLen)
        {
            const uint32_t take = std::min<uint32_t>(16u - s.carryLen, n);
            std::memcpy(s.carry + s.carryLen, d, take);
            s.carryLen = static_cast<uint8_t>(s.carryLen + take);
            d += take;
            n -= take;
            if (s.carryLen < 16)
                return;
            s.carryLen = 0;
            qword(s, s.carry);
        }
        while (n >= 16)
        {
            if (s.inTag && s.flg >= 2)
            { // IMAGE em bloco: sem passar qword a qword
                const uint64_t take = std::min<uint64_t>(n / 16u, s.imageQw);
                imageData(d, take * 16u);
                d += take * 16u;
                n -= static_cast<uint32_t>(take * 16u);
                s.imageQw -= static_cast<uint32_t>(take);
                if (!s.imageQw)
                    s.inTag = false;
                continue;
            }
            qword(s, d);
            d += 16;
            n -= 16;
        }
        if (n)
        {
            std::memcpy(s.carry, d, n);
            s.carryLen = static_cast<uint8_t>(n);
        }
    }

    void Frontend::qword(PathState &s, const uint8_t *q)
    {
        uint64_t lo, hi;
        std::memcpy(&lo, q, 8);
        std::memcpy(&hi, q + 8, 8);
        if (!s.inTag)
        {
            ++m_stats.tags;
            s.nloop = static_cast<uint32_t>(lo & 0x7FFFu);
            s.flg = static_cast<uint8_t>((lo >> 58) & 3u);
            s.nreg = static_cast<uint8_t>((lo >> 60) & 0xFu);
            if (!s.nreg)
                s.nreg = 16;
            s.regs = hi;
            s.regIdx = 0;
            if (((lo >> 46) & 1u) && s.flg == 0) // PRE só vale em PACKED
                writePrim((lo >> 47) & 0x7FFu);
            if (!s.nloop)
                return;
            s.inTag = true;
            if (s.flg == 0) s.loopLeft = s.nloop;
            else if (s.flg == 1) s.dwordsLeft = static_cast<uint64_t>(s.nloop) * s.nreg;
            else s.imageQw = s.nloop;
            return;
        }
        switch (s.flg)
        {
        case 0:
            packed(static_cast<unsigned>((s.regs >> (4u * s.regIdx)) & 0xFu), lo, hi);
            if (++s.regIdx >= s.nreg)
            {
                s.regIdx = 0;
                if (--s.loopLeft == 0)
                    s.inTag = false;
            }
            break;
        case 1:
            for (int k = 0; k < 2 && s.dwordsLeft; ++k)
            { // se o total de dwords é ímpar, o último dword do qword é preenchimento e fica de fora
                const unsigned d = static_cast<unsigned>((s.regs >> (4u * s.regIdx)) & 0xFu);
                if (d <= reg::FOG || d == reg::XYZF3 || d == reg::XYZ3)
                    writeReg(static_cast<uint8_t>(d), k ? hi : lo);
                if (++s.regIdx >= s.nreg)
                    s.regIdx = 0;
                --s.dwordsLeft;
            }
            if (!s.dwordsLeft)
                s.inTag = false;
            break;
        default:
            imageData(q, 16);
            if (--s.imageQw == 0)
                s.inTag = false;
            break;
        }
    }

    void Frontend::packed(unsigned d, uint64_t lo, uint64_t hi)
    {
        switch (d)
        {
        case 0: writePrim(lo & 0x7FFu); break;
        case 1:
            m_cur.r = lo & 0xFFu; m_cur.g = (lo >> 32) & 0xFFu; m_cur.b = hi & 0xFFu; m_cur.a = (hi >> 32) & 0xFFu;
            break; // o Q fica o último do ST
        case 2:
            m_cur.s = asFloat(static_cast<uint32_t>(lo)); m_cur.t = asFloat(static_cast<uint32_t>(lo >> 32));
            m_cur.q = asFloat(static_cast<uint32_t>(hi));
            break;
        case 3: m_cur.u = lo & 0x3FFFu; m_cur.v = (lo >> 32) & 0x3FFFu; break;
        case 4: case 12:
        {
            const uint64_t v = (lo & 0xFFFFu) | (((lo >> 32) & 0xFFFFu) << 16) | (((hi >> 4) & 0xFFFFFFu) << 32) |
                               (((hi >> 36) & 0xFFu) << 56);
            kickXYZ(v, true, d == 4 && !((hi >> 47) & 1u), d == 4);
            break;
        }
        case 5: case 13:
        {
            const uint64_t v = (lo & 0xFFFFu) | (((lo >> 32) & 0xFFFFu) << 16) | ((hi & 0xFFFFFFFFull) << 32);
            kickXYZ(v, false, d == 5 && !((hi >> 47) & 1u), d == 5);
            break;
        }
        case 6: case 7: case 8: case 9: stateReg(static_cast<uint8_t>(d), lo); break; // TEX0_1/2, CLAMP_1/2
        case 10: m_cur.fog = (hi >> 36) & 0xFFu; break;
        case 14: writeReg(static_cast<uint8_t>(hi & 0xFFu), lo); break; // A+D
        default: break; // 11, 15: NOP
        }
    }

    void Frontend::writeReg(uint8_t addr, uint64_t v)
    {
        ++m_stats.regWrites;
        switch (addr)
        {
        case reg::PRIM: writePrim(v & 0x7FFu); return;
        case reg::RGBAQ:
            m_cur.r = v & 0xFFu; m_cur.g = (v >> 8) & 0xFFu; m_cur.b = (v >> 16) & 0xFFu; m_cur.a = (v >> 24) & 0xFFu;
            m_cur.q = asFloat(static_cast<uint32_t>(v >> 32));
            return;
        case reg::ST: m_cur.s = asFloat(static_cast<uint32_t>(v)); m_cur.t = asFloat(static_cast<uint32_t>(v >> 32)); return;
        case reg::UV: m_cur.u = v & 0x3FFFu; m_cur.v = (v >> 16) & 0x3FFFu; return;
        case reg::XYZF2: kickXYZ(v, true, true, true); return;
        case reg::XYZ2: kickXYZ(v, false, true, true); return;
        case reg::XYZF3: kickXYZ(v, true, false, false); return;
        case reg::XYZ3: kickXYZ(v, false, false, false); return;
        case reg::FOG: m_cur.fog = (v >> 56) & 0xFFu; return;
        case reg::HWREG: imageData(reinterpret_cast<const uint8_t *>(&v), 8); return;
        case reg::SIGNAL: ++m_stats.signals; return;
        case reg::LABEL: return;
        case reg::FINISH: ++m_stats.finishes; return;
        default: stateReg(addr, v); return;
        }
    }

    void Frontend::stateReg(uint8_t addr, uint64_t v)
    {
        uint64_t *slot = nullptr;
        switch (addr)
        {
        case reg::TEX0_1: slot = &m_env.ctx[0].tex0; break;
        case reg::TEX0_2: slot = &m_env.ctx[1].tex0; break;
        case reg::TEX1_1: slot = &m_env.ctx[0].tex1; break;
        case reg::TEX1_2: slot = &m_env.ctx[1].tex1; break;
        case reg::CLAMP_1: slot = &m_env.ctx[0].clamp; break;
        case reg::CLAMP_2: slot = &m_env.ctx[1].clamp; break;
        case reg::MIPTBP1_1: slot = &m_env.ctx[0].miptbp1; break;
        case reg::MIPTBP1_2: slot = &m_env.ctx[1].miptbp1; break;
        case reg::MIPTBP2_1: slot = &m_env.ctx[0].miptbp2; break;
        case reg::MIPTBP2_2: slot = &m_env.ctx[1].miptbp2; break;
        case reg::XYOFFSET_1: slot = &m_env.ctx[0].xyoffset; break;
        case reg::XYOFFSET_2: slot = &m_env.ctx[1].xyoffset; break;
        case reg::SCISSOR_1: slot = &m_env.ctx[0].scissor; break;
        case reg::SCISSOR_2: slot = &m_env.ctx[1].scissor; break;
        case reg::ALPHA_1: slot = &m_env.ctx[0].alpha; break;
        case reg::ALPHA_2: slot = &m_env.ctx[1].alpha; break;
        case reg::TEST_1: slot = &m_env.ctx[0].test; break;
        case reg::TEST_2: slot = &m_env.ctx[1].test; break;
        case reg::FBA_1: slot = &m_env.ctx[0].fba; break;
        case reg::FBA_2: slot = &m_env.ctx[1].fba; break;
        case reg::FRAME_1: slot = &m_env.ctx[0].frame; break;
        case reg::FRAME_2: slot = &m_env.ctx[1].frame; break;
        case reg::ZBUF_1: slot = &m_env.ctx[0].zbuf; break;
        case reg::ZBUF_2: slot = &m_env.ctx[1].zbuf; break;
        case reg::PRMODECONT: slot = &m_env.prmodecont; break;
        case reg::PRMODE: slot = &m_env.prmode; break;
        case reg::TEXCLUT: slot = &m_env.texclut; break;
        case reg::SCANMSK: slot = &m_env.scanmsk; break;
        case reg::TEXA: slot = &m_env.texa; break;
        case reg::FOGCOL: slot = &m_env.fogcol; break;
        case reg::DIMX: slot = &m_env.dimx; break;
        case reg::DTHE: slot = &m_env.dthe; break;
        case reg::COLCLAMP: slot = &m_env.colclamp; break;
        case reg::PABE: slot = &m_env.pabe; break;
        case reg::TEX2_1:
        case reg::TEX2_2:
        {
            uint64_t &tex0 = m_env.ctx[addr == reg::TEX2_2 ? 1 : 0].tex0;
            constexpr uint64_t kTex2Mask = (0x3Full << 20) | (0x7FFFFFFull << 37);
            const uint64_t next = (tex0 & ~kTex2Mask) | (v & kTex2Mask);
            if (next == tex0)
                return;
            flushBatch();
            tex0 = next;
            return;
        }
        case reg::BITBLTBUF: m_bitbltbuf = v; return;
        case reg::TRXPOS: m_trxpos = v; return;
        case reg::TRXREG: m_trxreg = v; return;
        case reg::TRXDIR: trxdir(v); return;
        case reg::TEXFLUSH: flushBatch(); m_be.textureFlush(); return;
        default:
            ++m_stats.unknownRegs;
            if (addr < 128u)
                m_stats.unknownSeen[addr >> 6] |= 1ull << (addr & 63u);
            return;
        }
        if (*slot == v)
            return; // mesmo valor: não parte o lote
        flushBatch();
        *slot = v;
        if (addr == reg::PRMODECONT || addr == reg::PRMODE)
            updateAttr();
    }

    // ---------------------------------------------------------------- primitivas

    void Frontend::updateAttr()
    {
        m_attr = attrFrom((m_env.prmodecont & 1u) ? m_primReg : m_env.prmode);
    }

    void Frontend::writePrim(uint64_t v)
    {
        flushBatch();
        m_primReg = v;
        m_prim = static_cast<Prim>(v & 7u);
        m_queueN = 0;
        m_cur.q = 1.0f; // (manual do GS: escrever PRIM zera o Q; ainda por conferir contra um dump real)
        updateAttr();
    }

    void Frontend::kickXYZ(uint64_t v, bool hasF, bool kick, bool counted)
    {
        if (counted && m_kickObs)
        {
            const Context &c = m_env.ctx[m_attr.ctxt ? 1 : 0];
            m_kickObs(c.frame, c.test, c.tex0, m_primReg);
        }
        Vertex vt = m_cur;
        vt.x = static_cast<int32_t>(v & 0xFFFFu);
        vt.y = static_cast<int32_t>((v >> 16) & 0xFFFFu);
        if (hasF)
        {
            vt.z = static_cast<uint32_t>((v >> 32) & 0xFFFFFFu);
            vt.fog = m_cur.fog = static_cast<uint8_t>((v >> 56) & 0xFFu);
        }
        else
            vt.z = static_cast<uint32_t>(v >> 32);
        ++m_stats.vertices;
        push(vt, kick);
    }

    void Frontend::push(const Vertex &v, bool kick)
    {
        Vertex *q = m_queue;
        switch (m_prim)
        {
        case Prim::Point:
            if (kick) emit(DrawKind::Point, &v, 1);
            return;
        case Prim::Line:
            q[m_queueN++] = v;
            if (m_queueN == 2) { if (kick) emit(DrawKind::Line, q, 2); m_queueN = 0; }
            return;
        case Prim::LineStrip:
            q[m_queueN++] = v;
            if (m_queueN == 2) { if (kick) emit(DrawKind::Line, q, 2); q[0] = q[1]; m_queueN = 1; }
            return;
        case Prim::Triangle:
            q[m_queueN++] = v;
            if (m_queueN == 3) { if (kick) emit(DrawKind::Triangle, q, 3); m_queueN = 0; }
            return;
        case Prim::TriStrip:
            q[m_queueN++] = v;
            if (m_queueN == 3) { if (kick) emit(DrawKind::Triangle, q, 3); q[0] = q[1]; q[1] = q[2]; m_queueN = 2; }
            return;
        case Prim::TriFan:
            q[m_queueN++] = v;
            if (m_queueN == 3) { if (kick) emit(DrawKind::Triangle, q, 3); q[1] = q[2]; m_queueN = 2; }
            return;
        case Prim::Sprite:
            q[m_queueN++] = v;
            if (m_queueN == 2) { if (kick) emit(DrawKind::Sprite, q, 2); m_queueN = 0; }
            return;
        case Prim::Invalid: return;
        }
    }

    void Frontend::emit(DrawKind kind, const Vertex *a, uint32_t n)
    {
        if (!m_pending.empty() && (m_batchKind != kind || m_pending.size() >= kMaxPending))
            flushBatch();
        if (m_pending.empty())
        {
            m_batchKind = kind;
            m_batchAttr = m_attr;
            m_batchPrimReg = m_primReg;
        }
        m_pending.insert(m_pending.end(), a, a + n);
        ++m_stats.kicks;
    }

    void Frontend::flushBatch()
    {
        if (m_pending.empty())
            return;
        DrawCall c;
        c.kind = m_batchKind;
        c.attr = m_batchAttr;
        c.primReg = m_batchPrimReg;
        c.env = &m_env;
        c.ctx = &m_env.ctx[m_batchAttr.ctxt ? 1 : 0];
        c.verts = m_pending.data();
        c.vertexCount = static_cast<uint32_t>(m_pending.size());
        c.primCount = c.vertexCount / vertsPer(m_batchKind);
        ++m_stats.drawCalls;
        m_be.draw(c);
        m_pending.clear();
    }

    void Frontend::flush()
    {
        flushBatch();
        m_be.flush();
    }

    // ---------------------------------------------------------------- transferências

    Transfer Frontend::makeTransfer(bool hostIsDest) const
    {
        Transfer t;
        t.sbp = bits(m_bitbltbuf, 0, 14); t.sbw = bits(m_bitbltbuf, 16, 6); t.spsm = bits(m_bitbltbuf, 24, 6);
        t.dbp = bits(m_bitbltbuf, 32, 14); t.dbw = bits(m_bitbltbuf, 48, 6); t.dpsm = bits(m_bitbltbuf, 56, 6);
        t.ssax = bits(m_trxpos, 0, 11); t.ssay = bits(m_trxpos, 16, 11);
        t.dsax = bits(m_trxpos, 32, 11); t.dsay = bits(m_trxpos, 48, 11);
        t.dir = bits(m_trxpos, 59, 2);
        t.rrw = bits(m_trxreg, 0, 12); t.rrh = bits(m_trxreg, 32, 12);
        t.psm = hostIsDest ? t.dpsm : t.spsm;
        t.bytes = (static_cast<uint64_t>(t.rrw) * t.rrh * psmBits(t.psm) + 7u) / 8u;
        return t;
    }

    void Frontend::trxdir(uint64_t v)
    {
        flushBatch(); // os desenhos pendentes vêm antes de qualquer coisa que mexa na VRAM
        endUpload();
        switch (v & 3u)
        {
        case 0:
        {
            const Transfer t = makeTransfer(true);
            if (t.bytes)
            {
                m_up = {true, t.bytes};
                ++m_stats.uploads;
                m_be.beginUpload(t);
            }
            break;
        }
        case 1:
        {
            const Transfer t = makeTransfer(false);
            ++m_stats.downloads;
            m_be.beginDownload(t);
            break;
        }
        case 2: ++m_stats.copies; m_be.localToLocal(makeTransfer(true)); break;
        default: break;
        }
    }

    void Frontend::imageData(const uint8_t *d, uint64_t n)
    {
        if (!m_up.active)
        {
            m_stats.imageDropped += n;
            return;
        }
        const uint64_t take = std::min(n, m_up.remaining);
        if (take)
        {
            m_be.upload(d, static_cast<uint32_t>(take));
            m_up.remaining -= take;
            m_stats.uploadBytes += take;
        }
        m_stats.imageDropped += n - take; // preenchimento até o qword
        if (!m_up.remaining)
            endUpload();
    }

    void Frontend::endUpload()
    {
        if (!m_up.active)
            return;
        m_up.active = false;
        m_be.endUpload();
    }

    uint32_t Frontend::readFifo(uint32_t qwords, uint8_t *out)
    {
        flushBatch();
        const uint32_t bytes = qwords * 16u;
        const uint32_t got = std::min(m_be.download(out, bytes), bytes);
        if (got < bytes)
            std::memset(out + got, 0, bytes - got);
        return bytes;
    }

    void Frontend::vsync(uint8_t field)
    {
        flushBatch();
        ++m_stats.vsyncs;
        m_be.vsync(field, m_priv);
    }

    void Frontend::privRegs(const uint8_t *raw)
    {
        const auto rd = [raw](size_t off) { uint64_t v; std::memcpy(&v, raw + off, 8); return v; };
        m_priv.pmode = rd(0x00); m_priv.smode1 = rd(0x10); m_priv.smode2 = rd(0x20);
        m_priv.dispfb1 = rd(0x70); m_priv.display1 = rd(0x80); m_priv.dispfb2 = rd(0x90); m_priv.display2 = rd(0xA0);
        m_priv.bgcolor = rd(0xE0);
    }
} // namespace hlgs
