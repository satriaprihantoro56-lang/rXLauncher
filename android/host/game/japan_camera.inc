// Ultrawide for SLPS-25837. Its own state on purpose: g_rdram stays null, so no European-address code wakes up.
// Addresses matched against SLES-55605 (camera matrices 0x10DD00, overlay 0x6C6D00, round-end panel 0x617D3C).
namespace japan
{
    constexpr uint32_t kCameraFn = 0x10DAF0u, kOverlay = 0x6B3F00u, kRoundEnd = 0x60763Cu, kXScale = 0x274u;

    uint8_t *s_ram = nullptr;
    PS2Runtime::RecompiledFunction s_original = nullptr;

    uint32_t word(uint32_t address)
    {
        uint32_t v;
        std::memcpy(&v, s_ram + (address & 0x1FFFFFFu), 4);
        return v;
    }

    // Wide only inside a fight; menus keep the game's own picture, as in the European build.
    bool wide()
    {
        return hl_game::g_cameraXScale.load(std::memory_order_relaxed) < 0.999f &&
               std::memcmp(s_ram + kOverlay, "MWo3", 4) == 0 && word(kOverlay + 4u) == 1u && word(kRoundEnd) == 0u;
    }

    void camera(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        static uint32_t s_cameras[16];
        static float s_own[16];
        static uint32_t s_count = 0u;
        const uint32_t object = GPR_U32(ctx, 4);
        uint8_t *field = rdram + ((object + kXScale) & 0x1FFFFFFu);
        const float scale = hl_game::g_cameraXScale.load(std::memory_order_relaxed);
        uint32_t i = 0u;
        while (i < s_count && s_cameras[i] != object)
            ++i;
        float now;
        std::memcpy(&now, field, 4);
        if (wide())
        {
            if (i == s_count && s_count < 16u)
            {
                s_cameras[s_count] = object;
                s_own[s_count++] = (now >= 0.25f && now <= 4.0f) ? now : 1.0f;
            }
            std::memcpy(field, &scale, 4);
        }
        else if (i < s_count && now == scale)
            std::memcpy(field, &s_own[i], 4);
        s_original(rdram, ctx, runtime);
    }

    void onVsync(PS2Runtime *runtime, uint64_t tick)
    {
        if (g_prevVsync)
            g_prevVsync(runtime, tick);
        if (s_ram == nullptr)
        {
            s_ram = runtime->memory().getRDRAM();
            s_original = runtime->lookupFunction(kCameraFn);
            if (s_original != nullptr)
                runtime->registerFunction(kCameraFn, camera);
        }
        if (hl_game::g_wideCameraOut != nullptr && s_original != nullptr)
            hl_game::g_wideCameraOut(wide());
    }
}
