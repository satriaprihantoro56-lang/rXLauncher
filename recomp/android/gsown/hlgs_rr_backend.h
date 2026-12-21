// hlgs: ponte entre o front-end do Hidden Leaf (hlgs::Backend) e o `GSRasterBackend` do Rumble Racing para Android.
//
// O Rumble Racing já tem, sem ARMSX2, um renderizador de GS inteiro atrás da interface `GSRasterBackend`:
//   - `GSCpuBackend`            rasterizador em software (referência exata, lento): serve de golden no PC;
//   - `CreateDiligentGSBackend` rasterizador em GPU (Diligent Core, Vulkan), o que roda no celular.
// Este adaptador só traduz: DrawCall -> GSPrimitiveBatch, Transfer -> GSTransferCommand, vsync -> Present. Quem escolhe o
// backend é quem constrói o `RrBackend`, então o mesmo front-end e o mesmo teste valem para os dois.
//
// Código do Rumble Racing: https://github.com/Cholifbima/Rumble-Racing-Android (GPL-3.0), sobre PS2Recomp (GPL-3.0).
// Ele não é copiado para este repositório: `tools/rr_engine.sh` monta a árvore em build/rr-engine (ver NOTICE em docs).
#pragma once
#include <cstdint>
#include <functional>
#include <memory>
#include <vector>
#include "hlgs_backend.h"
#include "runtime/gs/gs_backend.h"

namespace hlgs
{
    class RrBackend final : public Backend
    {
    public:
        // Imagem pronta para a tela (RGBA8, `stride` pixels por linha), uma por vsync com display ligado.
        using FrameSink = std::function<void(const PresentationFrame &)>;

        explicit RrBackend(std::unique_ptr<GSRasterBackend> raster);
        ~RrBackend() override;

        void setFrameSink(FrameSink s) { m_sink = std::move(s); }

        void draw(const DrawCall &call) override;
        void beginUpload(const Transfer &t) override;
        void upload(const uint8_t *data, uint32_t size) override;
        void endUpload() override;
        void localToLocal(const Transfer &t) override;
        void beginDownload(const Transfer &t) override;
        uint32_t download(uint8_t *dst, uint32_t maxBytes) override;
        void textureFlush() override;
        void vsync(uint8_t field, const PrivRegs &priv) override;
        void flush() override;

        GSRasterBackend &raster() { return *m_raster; }
        const PresentationFrame &lastFrame() const { return m_last; }
        uint64_t drawnPrims() const { return m_prims; }

        // Decodificadores puros (visíveis para o teste): registradores crus do GS -> estruturas do Rumble.
        static GSContext decodeContext(const Context &c);
        static GSDrawState decodeState(const DrawCall &call);
        static GSTransferCommand decodeTransfer(const Transfer &t, uint32_t direction);

    private:
        std::unique_ptr<GSRasterBackend> m_raster;
        std::vector<uint8_t> m_vram;   // 4 MB de memória local do GS; o backend escreve nela (CPU) ou a espelha (GPU)
        FrameSink m_sink;
        PresentationFrame m_last;
        PrivRegs m_privLast;
        uint64_t m_vsyncTick = 0, m_prims = 0;
        GSFrameReg m_lastFrames[2];    // FRAME_1/2 do último desenho: o Present usa para achar o buffer em exibição
    };
} // namespace hlgs
