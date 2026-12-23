#pragma once

#include <cstdint>

namespace hl::platform
{
    struct PadState
    {
        uint32_t buttons = 0;
        uint8_t lx = 0x80;
        uint8_t ly = 0x80;
        uint8_t rx = 0x80;
        uint8_t ry = 0x80;
    };

    struct WindowInfo
    {
        void *nativeWindow = nullptr;
        int width = 0;
        int height = 0;
    };

    class Host
    {
    public:
        virtual ~Host() = default;

        virtual WindowInfo window() const = 0;
        virtual uint64_t ticksMs() const = 0;
        virtual PadState pollPad() = 0;
        virtual void log(const char *tag, const char *message) = 0;
        virtual void showError(const char *title, const char *message) = 0;
    };
} // namespace hl::platform
