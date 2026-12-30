    void advFree(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        g_advFreeTick = g_tick;
        g_advFreeArea.store(g_area.load(std::memory_order_relaxed), std::memory_order_relaxed);
        g_advFreeOriginal(rdram, ctx, runtime);
    }
    constexpr uint32_t kAdvTalk = 0x7F3F60u;
    PS2Runtime::RecompiledFunction g_advTalkOriginal = nullptr;
    uint64_t g_advTalkTick = 0;
    void advTalk(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        g_advTalkTick = g_tick;
        g_advTalkOriginal(rdram, ctx, runtime);
    }

    void hookAdv(uint32_t address, PS2Runtime::RecompiledFunction &original, PS2Runtime::RecompiledFunction hook)
    {
        if (&nsun5_adv_table == nullptr || original != nullptr || address < nsun5_adv_base)
            return;
        const uint32_t slot = (address - nsun5_adv_base) >> 2;
        if (slot < nsun5_adv_slots && nsun5_adv_table[slot] != nullptr)
        {
            original = nsun5_adv_table[slot];
            nsun5_adv_table[slot] = hook;
        }
    }

    void hookOverlay()
    {
        static bool s_loggedAdv = false;
        hookAdv(kAdvFree, g_advFreeOriginal, advFree);
        hookAdv(kAdvTalk, g_advTalkOriginal, advTalk);
        if (!s_loggedAdv)
        {
            s_loggedAdv = true;
            const bool advLinked = (&nsun5_adv_table != nullptr);
            std::fprintf(stderr, "[overlay] advLinked=%d advBase=0x%x advSlots=%u advFree=%d advTalk=%d btlLinked=%d\n",
                         advLinked ? 1 : 0,
                         advLinked ? nsun5_adv_base : 0u,
                         advLinked ? nsun5_adv_slots : 0u,
                         g_advFreeOriginal != nullptr ? 1 : 0,
                         g_advTalkOriginal != nullptr ? 1 : 0,
                         (&nsun5_btl_table != nullptr) ? 1 : 0);
        }
        if (&nsun5_btl_table == nullptr || g_promptOriginal != nullptr)
            return;
        const uint32_t slot = (kPromptPressed - nsun5_btl_base) >> 2;
        if (slot < nsun5_btl_slots && nsun5_btl_table[slot] != nullptr)
        {
            g_promptOriginal = nsun5_btl_table[slot];
            nsun5_btl_table[slot] = promptPressed;
        }
    }

    constexpr uint32_t kMsBuildList = 0x395CE0u, kMsChoose = 0x395DC0u, kMsUnavailable = 0x395F20u, kModeText = 0x3D1850u, kMenuText = 0x3D18A0u;
    constexpr uint32_t kPlaySound = 0x1DD470u;
    constexpr uint32_t kMsCount = 0x04u, kMsIds = 0x08u, kMsCursor = 0x24u, kMsMax = 7u;
    constexpr uint32_t kOnlineMode = 3u, kUnavailableText = 4u;
    constexpr uint32_t kSoundRefused = 0x3Fu, kSoundChosen = 0x58u;
    constexpr uint32_t kTextOverlay = 0x8F3D00u;
    constexpr uint32_t kOnlineStrings = 0xFE000u, kOnlineStringMax = 0x100u;
    std::atomic<bool> g_menuOnlineEnv{std::getenv("HL_MENU_ONLINE") != nullptr && std::getenv("HL_MENU_ONLINE")[0] == '1'};
    PS2Runtime::RecompiledFunction g_msBuildOriginal = nullptr, g_msChooseOriginal = nullptr, g_msUnavailableOriginal = nullptr, g_modeTextOriginal = nullptr,
                                   g_menuTextOriginal = nullptr, g_playSoundOriginal = nullptr;
    bool g_onlineSound = false;
    uint64_t g_onlineSoundTick = 0u;
    int g_onlineStringsOk = -1;
    std::atomic<uint32_t> g_modeSelectObj{0u};
    std::atomic<uint64_t> g_modeSelectTick{0u};
    std::atomic<uint64_t> g_modeTextTick{0u};

