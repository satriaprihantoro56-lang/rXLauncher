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

        static GSContext decodeContext(const Context &c);
        static GSDrawState decodeState(const DrawCall &call);
        static GSTransferCommand decodeTransfer(const Transfer &t, uint32_t direction);

    private:
        std::unique_ptr<GSRasterBackend> m_raster;
        std::vector<uint8_t> m_vram;
        FrameSink m_sink;
        PresentationFrame m_last;
        PrivRegs m_privLast;
        uint64_t m_vsyncTick = 0, m_prims = 0;
        GSFrameReg m_lastFrames[2];
    };
}
