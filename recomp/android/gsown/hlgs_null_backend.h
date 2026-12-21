// hlgs: backend que não desenha: conta. `SurveyBackend` agrupa os vértices por estado de desenho no mesmo formato
// `[survey]` de hl_survey.h, então tools/hl_fallback_report.py lê a saída; e é a medida da etapa A: tudo que o jogo
// desenha (menu, HUD, campanha, luta), visto pelo front-end mandatório do backend próprio.
#pragma once
#include <cstdio>
#include <vector>
#include "hlgs_backend.h"
#include "../gsx/hl_survey.h"

namespace hlgs
{
    class SurveyBackend : public Backend
    {
    public:
        uint64_t draws = 0, prims = 0, verts = 0, uploadBytes = 0, uploadsDone = 0, downloads = 0, copies = 0, vsyncs = 0, texFlushes = 0;
        uint64_t perKind[4] = {};
        std::FILE *out = nullptr;      // onde sai o [survey] (stderr se nulo)
        uint32_t reportEvery = 250;    // vsyncs

        void draw(const DrawCall &c) override
        {
            ++draws;
            prims += c.primCount;
            verts += c.vertexCount;
            perKind[static_cast<int>(c.kind)] += c.primCount;
            m_survey.add(hl_survey::makeKey(c.ctx->frame, c.ctx->test, c.ctx->tex0, static_cast<uint32_t>(c.primReg)), c.vertexCount);
        }
        void beginUpload(const Transfer &) override {}
        void upload(const uint8_t *, uint32_t n) override { uploadBytes += n; }
        void endUpload() override { ++uploadsDone; }
        void localToLocal(const Transfer &) override { ++copies; }
        void beginDownload(const Transfer &) override { ++downloads; }
        uint32_t download(uint8_t *, uint32_t) override { return 0; }
        void textureFlush() override { ++texFlushes; }
        void vsync(uint8_t, const PrivRegs &) override
        {
            if (++vsyncs % reportEvery == 0 && !m_survey.empty())
            {
                m_survey.report(out ? out : stderr, vsyncs, 12);
                m_survey.clear();
            }
        }

    private:
        hl_survey::Survey m_survey;
    };
} // namespace hlgs
