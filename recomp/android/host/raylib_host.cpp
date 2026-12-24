#include "raylib.h"

#include "hl_host_pad.h"

#include <atomic>

std::atomic<unsigned> g_hlPadButtons{0};
std::atomic<unsigned> g_hlPadAxes{0x80808080u};

namespace
{
    unsigned padBit(int button)
    {
        switch (button)
        {
        case GAMEPAD_BUTTON_MIDDLE_LEFT: return 0x0001u;
        case GAMEPAD_BUTTON_LEFT_THUMB: return 0x0002u;
        case GAMEPAD_BUTTON_RIGHT_THUMB: return 0x0004u;
        case GAMEPAD_BUTTON_MIDDLE_RIGHT: return 0x0008u;
        case GAMEPAD_BUTTON_LEFT_FACE_UP: return 0x0010u;
        case GAMEPAD_BUTTON_LEFT_FACE_RIGHT: return 0x0020u;
        case GAMEPAD_BUTTON_LEFT_FACE_DOWN: return 0x0040u;
        case GAMEPAD_BUTTON_LEFT_FACE_LEFT: return 0x0080u;
        case GAMEPAD_BUTTON_LEFT_TRIGGER_2: return 0x0100u;
        case GAMEPAD_BUTTON_RIGHT_TRIGGER_2: return 0x0200u;
        case GAMEPAD_BUTTON_LEFT_TRIGGER_1: return 0x0400u;
        case GAMEPAD_BUTTON_RIGHT_TRIGGER_1: return 0x0800u;
        case GAMEPAD_BUTTON_RIGHT_FACE_UP: return 0x1000u;
        case GAMEPAD_BUTTON_RIGHT_FACE_RIGHT: return 0x2000u;
        case GAMEPAD_BUTTON_RIGHT_FACE_DOWN: return 0x4000u;
        case GAMEPAD_BUTTON_RIGHT_FACE_LEFT: return 0x8000u;
        default: return 0u;
        }
    }
}

extern "C"
{
    void SetConfigFlags(unsigned int) {}
    void InitWindow(int, int, const char *) {}
    void CloseWindow(void) {}
    bool WindowShouldClose(void) { return false; }
    bool IsWindowReady(void) { return true; }
    void SetTargetFPS(int) {}
    int GetScreenWidth(void) { return 640; }
    int GetScreenHeight(void) { return 448; }
    void InitAudioDevice(void) {}
    void CloseAudioDevice(void) {}
    bool IsAudioDeviceReady(void) { return false; }
    Wave LoadWaveFromMemory(const char *, const unsigned char *, int) { return {}; }
    void UnloadWave(Wave) {}
    Sound LoadSoundFromWave(Wave) { return {}; }
    void UnloadSound(Sound) {}
    void PlaySound(Sound) {}
    void StopSound(Sound) {}
    bool IsSoundPlaying(Sound) { return false; }
    void SetSoundPitch(Sound, float) {}
    void SetSoundVolume(Sound, float) {}
    bool IsKeyDown(int) { return false; }
    bool IsKeyPressed(int) { return false; }
    bool IsGamepadAvailable(int gamepad) { return gamepad == 0; }
    bool IsGamepadButtonDown(int gamepad, int button)
    {
        return gamepad == 0 && (g_hlPadButtons.load(std::memory_order_relaxed) & padBit(button)) != 0u;
    }
    float GetGamepadAxisMovement(int gamepad, int axis)
    {
        if (gamepad != 0 || axis < 0 || axis > 3)
            return 0.0f;
        const unsigned axes = g_hlPadAxes.load(std::memory_order_relaxed);
        const int value = static_cast<int>((axes >> (8 * axis)) & 0xFFu);
        return (value - 128) / 128.0f;
    }
}
