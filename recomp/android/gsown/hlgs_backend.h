// hlgs: a interface que o front-end chama. O backend Vulkan (etapa B) implementa isto; `NullBackend` só conta.
#pragma once
#include "hlgs_types.h"

namespace hlgs
{
    class Backend
    {
    public:
        virtual ~Backend() = default;

        // Primitivas já montadas (listas), todas com o mesmo estado.
        virtual void draw(const DrawCall &call) = 0;

        // Host -> memória local do GS (TRXDIR=0). `upload` recebe só bytes úteis (sem o preenchimento do GIF).
        virtual void beginUpload(const Transfer &t) = 0;
        virtual void upload(const uint8_t *data, uint32_t size) = 0;
        virtual void endUpload() = 0;

        virtual void localToLocal(const Transfer &t) = 0;     // TRXDIR=2
        virtual void beginDownload(const Transfer &t) = 0;    // TRXDIR=1; os dados saem em download()
        // Escreve até maxBytes em dst; devolve quantos escreveu (o resto o front-end zera).
        virtual uint32_t download(uint8_t *dst, uint32_t maxBytes) = 0;

        virtual void textureFlush() {}                        // TEXFLUSH
        virtual void vsync(uint8_t field, const PrivRegs &priv) = 0;
        virtual void flush() {}
    };
} // namespace hlgs
