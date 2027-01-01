// Ultrawide for SLPS-25837. Its own state on purpose: g_rdram stays null, so no European-address code wakes up.
// Addresses matched against SLES-55605 (camera matrices 0x10DD00, fighter input 0x21E660, overlay 0x6C6D00,
// round-end panel 0x617D3C).
namespace japan
{
    constexpr uint32_t kCameraFn = 0x10DAF0u, kOverlay = 0x6B3F00u, kRoundEnd = 0x60763Cu, kXScale = 0x274u, kFighterInput = 0x217320u, kHealth = 0x6Cu;

    uint8_t *s_ram = nullptr;
    PS2Runtime::RecompiledFunction s_original = nullptr;
    PS2Runtime::RecompiledFunction s_input = nullptr;
    uint64_t s_tick = 0u, s_fighterTick = 0u, s_koTick = 0u;

    uint32_t word(uint32_t address)
    {
        uint32_t v;
        std::memcpy(&v, s_ram + (address & 0x1FFFFFFu), 4);
        return v;
    }

    // Wide only inside a fight; menus keep the game's own picture, as in the European build.
    // The fight overlay alone is not enough: it is also loaded on Game Modes and Ninja Select. A fighter
    // must have moved. After that stay wide through pauses and Jutsu until the overlay or the round ends.
    bool wide()
    {
        static bool s_inFight = false;
        if (hl_game::g_cameraXScale.load(std::memory_order_relaxed) >= 0.999f)
            return false;
        if (std::memcmp(s_ram + kOverlay, "MWo3", 4) != 0 || word(kOverlay + 4u) != 1u || word(kRoundEnd) != 0u)
        {
            s_inFight = false;
            return false;
        }
        if (s_fighterTick != 0u && s_tick - s_fighterTick < 6u)
            s_inFight = true;
        // A lost fight can go back to the menus without the round-end panel (see camera.inc).
        else if (s_koTick != 0u && s_fighterTick - s_koTick < 6u && s_tick - s_fighterTick >= 180u)
            s_inFight = false;
        return s_inFight;
    }

    void fighterInput(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        s_fighterTick = s_tick;
        float health;
        std::memcpy(&health, rdram + ((GPR_U32(ctx, 4) + kHealth) & 0x1FFFFFFu), 4);
        if (health <= 0.0f)
            s_koTick = s_tick;
        s_input(rdram, ctx, runtime);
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
        s_tick = tick;
        if (s_ram == nullptr)
        {
            s_ram = runtime->memory().getRDRAM();
            s_original = runtime->lookupFunction(kCameraFn);
            if (s_original != nullptr)
                runtime->registerFunction(kCameraFn, camera);
            s_input = runtime->lookupFunction(kFighterInput);
            if (s_input != nullptr)
                runtime->registerFunction(kFighterInput, fighterInput);
            std::fprintf(stderr, "[cam] jp hooks: camera %d, fighter %d\n", s_original != nullptr, s_input != nullptr);
        }
        if (hl_game::g_wideCameraOut != nullptr && s_original != nullptr)
            hl_game::g_wideCameraOut(wide());
    }
}
