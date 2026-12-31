#pragma once
#include "hlgs_types.h"

namespace hlgs
{
    class Backend
    {
    public:
        virtual ~Backend() = default;

        virtual void draw(const DrawCall &call) = 0;

        virtual void beginUpload(const Transfer &t) = 0;
        virtual void upload(const uint8_t *data, uint32_t size) = 0;
        virtual void endUpload() = 0;

        virtual void localToLocal(const Transfer &t) = 0;
        virtual void beginDownload(const Transfer &t) = 0;
        virtual uint32_t download(uint8_t *dst, uint32_t maxBytes) = 0;

        virtual void textureFlush() {}
        virtual void vsync(uint8_t field, const PrivRegs &priv) = 0;
        virtual void flush() {}
    };
}
