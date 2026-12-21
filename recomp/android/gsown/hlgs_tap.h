// hlgs: "tap" (etapa A2). Fica dentro do consumidor atual (hl_gsx.cpp): cada pacote que o libbt4gsx lê do ring também é
// dado a um Frontend próprio com backend que só conta. Nada é desenhado nem alterado; o ARMSX2 segue sendo quem desenha.
// Serve para provar, com o stream real, que o front-end lê o que o jogo manda antes de existir um backend de pixels.
//
// Ligado por HL_GS_OWN=survey (qualquer valor diferente de 0). Saída em stderr:
//   [gsown] vN fbp=.. n=..   o mesmo formato do [survey] do hl_native (vértices por estado de desenho FORA da luta),
//                            para `tools/hl_fallback_report.py --compare` mostrar onde as duas leituras divergem
//   [gsown-stats] vN ...     contadores do front-end (inclui a luta) e registradores que ele não conhece
// Tudo na thread de réplica (a que chama live_next), sem trava.
#pragma once
#include <cstdint>
#include <cstdio>
#include "hlgs_frontend.h"
#include "hlgs_null_backend.h"

namespace hlgs
{
    class Tap
    {
    public:
        explicit Tap(std::FILE *out, uint32_t every = 250);
        void header(const uint8_t *regs8192);
        void registers(const uint8_t *regs8192);
        void transfer(uint8_t path, const uint8_t *data, uint32_t size, bool sceneOn);
        void readFifo(); // só fecha o lote pendente; o dado de volta é do ARMSX2
        void vsync(uint8_t field, bool sceneOn);
        const Stats &stats() const { return m_fe.stats(); }
        uint64_t vsyncs() const { return m_v; }

    private:
        std::FILE *m_out;
        uint32_t m_every;
        SurveyBackend m_be;
        Frontend m_fe;
        hl_survey::Survey m_off;
        bool m_sceneOn = false;
        uint64_t m_v = 0;
        uint64_t m_unknownReported[2] = {};
    };

    namespace tap
    {
        bool enabled(); // HL_GS_OWN
        void header(const uint8_t *regs8192);
        void registers(const uint8_t *regs8192);
        void transfer(uint8_t path, const uint8_t *data, uint32_t size, bool sceneOn);
        void readFifo();
        void vsync(uint8_t field, bool sceneOn);
    } // namespace tap
} // namespace hlgs
