// hlgs: front-end do GS. Recebe os pacotes GIF (PATH1/2/3) do stream do jogo, decodifica as tags (PACKED, REGLIST,
// IMAGE), mantém os registradores, monta as primitivas (ponto, linha, tira, triângulo, leque, sprite) e entrega ao
// Backend lotes com o mesmo estado. Não depende de Vulkan nem do ARMSX2: roda e testa no PC.
//
// O que NÃO faz (de propósito, é tarefa do backend): rasterizar, swizzle da memória local, CLUT, texturas.
#pragma once
#include <cstdint>
#include <functional>
#include <vector>
#include "hlgs_backend.h"
#include "hlgs_regs.h"

namespace hlgs
{
    struct Stats
    {
        uint64_t tags = 0, regWrites = 0, unknownRegs = 0, vertices = 0, kicks = 0, drawCalls = 0, vsyncs = 0;
        uint64_t uploads = 0, uploadBytes = 0, downloads = 0, copies = 0, imageDropped = 0, finishes = 0, signals = 0;
        uint64_t unknownSeen[2] = {}; // bit n de [0] / [1]: o registrador n (0..127) foi escrito e o front-end não o conhece
    };

    class Frontend
    {
    public:
        explicit Frontend(Backend &backend);

        // Um pacote `Transfer` do stream: dados GIF de um caminho (1..3). Pode cortar uma tag ao meio.
        void path(uint8_t path, const uint8_t *data, uint32_t size);
        void vsync(uint8_t field);
        void privRegs(const uint8_t *raw8192);
        // Um pacote ReadFIFO2: devolve qwords*16 bytes em out (o que o backend não tiver vai zerado).
        uint32_t readFifo(uint32_t qwords, uint8_t *out);
        void flush(); // manda ao backend o lote pendente

        // Chamado a cada escrita em XYZ2/XYZF2 (com ou sem ADC; XYZ3 não), com o estado do contexto da primitiva.
        // É a mesma contagem de "vértices por estado" do hl_native::observe, para comparar as duas leituras do stream.
        using KickObserver = std::function<void(uint64_t frame, uint64_t test, uint64_t tex0, uint64_t primReg)>;
        void setKickObserver(KickObserver o) { m_kickObs = std::move(o); }

        const Env &env() const { return m_env; }
        const Stats &stats() const { return m_stats; }

    private:
        struct PathState
        {
            bool inTag = false;
            uint8_t flg = 0, nreg = 0, regIdx = 0, carryLen = 0;
            uint32_t nloop = 0, loopLeft = 0, imageQw = 0;
            uint64_t regs = 0, dwordsLeft = 0;
            uint8_t carry[16] = {};
        };
        struct Xfer { bool active = false; uint64_t remaining = 0; };

        void qword(PathState &s, const uint8_t *q);
        void packed(unsigned d, uint64_t lo, uint64_t hi);
        void writeReg(uint8_t addr, uint64_t v);
        void stateReg(uint8_t addr, uint64_t v);
        void writePrim(uint64_t v);
        void updateAttr();
        void kickXYZ(uint64_t v, bool hasF, bool kick, bool counted);
        void push(const Vertex &v, bool kick);
        void emit(DrawKind kind, const Vertex *a, uint32_t n);
        void flushBatch();
        void trxdir(uint64_t v);
        Transfer makeTransfer(bool host_is_dest) const;
        void imageData(const uint8_t *d, uint64_t n);
        void endUpload();

        Backend &m_be;
        Env m_env;
        PrivRegs m_priv;
        Vertex m_cur;
        Prim m_prim = Prim::Invalid;
        uint64_t m_primReg = 0;
        PrimAttr m_attr;
        Vertex m_queue[3];
        uint32_t m_queueN = 0;
        std::vector<Vertex> m_pending;
        DrawKind m_batchKind = DrawKind::Triangle;
        PrimAttr m_batchAttr;
        uint64_t m_batchPrimReg = 0;
        PathState m_paths[4];
        uint64_t m_bitbltbuf = 0, m_trxpos = 0, m_trxreg = 0;
        Xfer m_up;
        Stats m_stats;
        KickObserver m_kickObs;
    };
} // namespace hlgs
