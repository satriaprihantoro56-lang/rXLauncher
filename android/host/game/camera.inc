    bool wideCamera()
    {
        // Once a fight is seen, stay wide until the fight overlay or round ends. Pauses, hit stops and
        // Jutsu stop the fighter tick for a while, and the picture must not jump to 4:3 and back.
        static bool s_inFight = false;
        // Penuh/4:3: no wider camera, so the renderer must not apply its 21:9 per-draw rules.
        if (hl_game::g_cameraXScale.load(std::memory_order_relaxed) >= 0.999f)
            return false;
        const int mode = hl_game::overlay();
        if (mode != 1 || read32(kRoundEndPanel) != 0u)
        {
            s_inFight = false;
            // v2.38: menus stay on the game's own camera; the renderer keeps their 2D shape in 16:9 / 21:9.
            // HL_WIDE_MENU=1 = v2.36 (wider camera outside a fight too; the renderer then leaves 2D stretched).
            static const bool s_wideMenu = [] { const char *e = std::getenv("HL_WIDE_MENU"); return e && e[0] == '1'; }();
            return mode == 2 || (mode != 1 && s_wideMenu);
        }
        if ((g_fighterTick != 0u && g_tick - g_fighterTick < 6u) || ougiOnScreen())
            s_inFight = true;
        // A lost fight can go back to the menus without the round-end panel. After a KO, 3 s with no
        // fighter and no Jutsu means the fight is over. A pause without a KO keeps the wide picture.
        else if (g_koTick != 0u && g_fighterTick - g_koTick < 6u && g_tick - g_fighterTick >= 180u &&
                 g_tick - g_ougiTick >= 180u)
            s_inFight = false;
        return s_inFight;
    }

    void cameraScale(uint8_t *rdram, uint32_t camera)
    {
        const bool wide = wideCamera();
        // A loading loop can update cameras without running the per-tick hook: keep both sides equal here,
        // or the picture is narrowed twice (camera and HUD).
        if (hl_game::g_wideCameraOut != nullptr)
            hl_game::g_wideCameraOut(wide);
        const float scale = wide ? hl_game::g_cameraXScale.load(std::memory_order_relaxed) : 1.0f;
        static float s_last = 1.0f;
        if (scale != s_last)
        {
            s_last = scale;
            std::fprintf(stderr, "[cam] v%llu x %.3f\n", static_cast<unsigned long long>(g_tick), scale);
        }
        static const bool s_camLog = std::getenv("HL_CAM_LOG") != nullptr;
        if (s_camLog)
        {
            static int s_n = 0;
            float before;
            std::memcpy(&before, rdram + ((camera + kCameraXScale) & 0x1FFFFFFu), 4);
            if (s_n < 40 && before != scale)
            {
                ++s_n;
                std::fprintf(stderr, "[cam] v%llu camera 0x%x +0x274 was %g, now %g\n", static_cast<unsigned long long>(g_tick), camera, before, scale);
            }
        }
        static uint32_t s_cameras[16];
        static float s_own[16];
        static uint32_t s_count = 0u;
        if (scale != 1.0f)
        {
            bool known = false;
            for (uint32_t i = 0; i < s_count; ++i)
                known = known || s_cameras[i] == camera;
            if (!known && s_count < 16u)
            {
                float own;
                std::memcpy(&own, rdram + ((camera + kCameraXScale) & 0x1FFFFFFu), 4);
                if (!(own >= 0.25f && own <= 4.0f))
                    own = 1.0f;
                s_own[s_count] = own;
                s_cameras[s_count++] = camera;
                if (s_camLog)
                    std::fprintf(stderr, "[cam] v%llu camera 0x%x made wide, its own scale %g\n", static_cast<unsigned long long>(g_tick), camera, own);
            }
            std::memcpy(rdram + ((camera + kCameraXScale) & 0x1FFFFFFu), &scale, 4);
        }
        else if (s_count != 0u)
        {
            const float wide = hl_game::g_cameraXScale.load(std::memory_order_relaxed);
            uint32_t live[64];
            uint32_t liveCount = 0u;
            for (uint32_t c = read32(kCameraList); c != 0u && liveCount < 64u; c = read32(c + kCameraNext))
            {
                if ((c & 3u) != 0u || c < 0x100000u || c >= 0x2000000u)
                    break;
                live[liveCount++] = c;
            }
            uint32_t back = 0u;
            for (uint32_t i = 0; i < s_count; ++i)
            {
                bool isLive = false;
                for (uint32_t j = 0; j < liveCount; ++j)
                    isLive = isLive || live[j] == s_cameras[i];
                if (!isLive)
                    continue;
                uint8_t *field = rdram + ((s_cameras[i] + kCameraXScale) & 0x1FFFFFFu);
                float now;
                std::memcpy(&now, field, 4);
                if (now == wide)
                {
                    std::memcpy(field, &s_own[i], 4);
                    ++back;
                }
            }
            std::fprintf(stderr, "[cam] v%llu %u of %u cameras back to the game's scale (%u cameras live)\n", static_cast<unsigned long long>(g_tick), back,
                         s_count, liveCount);
            s_count = 0u;
        }
    }

