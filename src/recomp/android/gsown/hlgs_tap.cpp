#include "hlgs_tap.h"

#include <cstdlib>
#include <cstring>

namespace hlgs
{
    Tap::Tap(std::FILE *out, uint32_t every) : m_out(out ? out : stderr), m_every(every ? every : 250), m_fe(m_be)
    {
        m_be.reportEvery = 0xFFFFFFFFu; // quem imprime é o Tap
        m_fe.setKickObserver([this](uint64_t frame, uint64_t test, uint64_t tex0, uint64_t prim) {
            if (!m_sceneOn)
                m_off.add(hl_survey::makeKey(frame, test, tex0, static_cast<uint32_t>(prim)), 1);
        });
    }

    void Tap::header(const uint8_t *regs) { m_fe.privRegs(regs); }
    void Tap::registers(const uint8_t *regs) { m_fe.privRegs(regs); }

    void Tap::transfer(uint8_t path, const uint8_t *data, uint32_t size, bool sceneOn)
    {
        m_sceneOn = sceneOn;
        m_fe.path(path, data, size);
    }

    void Tap::readFifo() { m_fe.flush(); }

    void Tap::vsync(uint8_t field, bool sceneOn)
    {
        m_fe.vsync(field);
        if (++m_v % m_every)
            return;
        if (!sceneOn)
            m_off.report(m_out, m_v, 12, "gsown");
        m_off.clear();
        const Stats &s = m_fe.stats();
        std::fprintf(m_out,
                     "[gsown-stats] v%llu tags=%llu regs=%llu kicks=%llu draws=%llu prims=%llu verts=%llu uploads=%llu (%llu B) "
                     "down=%llu copies=%llu img_dropped=%llu texflush=%llu\n",
                     static_cast<unsigned long long>(m_v), static_cast<unsigned long long>(s.tags),
                     static_cast<unsigned long long>(s.regWrites), static_cast<unsigned long long>(s.kicks),
                     static_cast<unsigned long long>(m_be.draws), static_cast<unsigned long long>(m_be.prims),
                     static_cast<unsigned long long>(m_be.verts), static_cast<unsigned long long>(s.uploads),
                     static_cast<unsigned long long>(s.uploadBytes), static_cast<unsigned long long>(s.downloads),
                     static_cast<unsigned long long>(s.copies), static_cast<unsigned long long>(s.imageDropped),
                     static_cast<unsigned long long>(m_be.texFlushes));
        for (int w = 0; w < 2; ++w)
        {
            const uint64_t fresh = s.unknownSeen[w] & ~m_unknownReported[w];
            for (int b = 0; b < 64; ++b)
                if (fresh >> b & 1u)
                    std::fprintf(m_out, "[gsown] register 0x%02X not known to the front end\n", w * 64 + b);
            m_unknownReported[w] |= fresh;
        }
    }

    namespace tap
    {
        namespace
        {
            Tap *instance()
            {
                static Tap *t = [] {
                    const char *on = std::getenv("HL_GS_OWN");
                    if (!on || !on[0] || on[0] == '0')
                        return static_cast<Tap *>(nullptr);
                    std::fprintf(stderr, "[gsown] front end reading the GS stream beside the GS (HL_GS_OWN=%s): counts only, draws nothing\n", on);
                    return new Tap(stderr);
                }();
                return t;
            }
        } // namespace
        bool enabled() { return instance() != nullptr; }
        void header(const uint8_t *r) { if (Tap *t = instance()) t->header(r); }
        void registers(const uint8_t *r) { if (Tap *t = instance()) t->registers(r); }
        void transfer(uint8_t p, const uint8_t *d, uint32_t n, bool s) { if (Tap *t = instance()) t->transfer(p, d, n, s); }
        void readFifo() { if (Tap *t = instance()) t->readFifo(); }
        void vsync(uint8_t f, bool s) { if (Tap *t = instance()) t->vsync(f, s); }
    } // namespace tap
} // namespace hlgs
