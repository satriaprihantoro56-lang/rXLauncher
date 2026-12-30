    void msBuildList(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t menu = GPR_U32(ctx, 4);
        g_msBuildOriginal(rdram, ctx, runtime);
        g_modeSelectObj.store(menu, std::memory_order_relaxed);
        g_modeSelectTick.store(g_tick, std::memory_order_relaxed);
        if (!menuOnline())
            return;
        const uint32_t count = read32(menu + kMsCount);
        if (count >= kMsMax)
            return;
        uint32_t at = count;
        for (uint32_t i = 0; i < count; ++i)
        {
            if (msEntry(menu, i) == kOnlineMode)
                return;
            if (msEntry(menu, i) == 1u)
                at = i + 1u;
        }
        for (uint32_t i = count; i > at; --i)
        {
            const uint32_t v = msEntry(menu, i - 1u);
            std::memcpy(rdram + ((menu + kMsIds + i * 4u) & 0x1FFFFFFu), &v, 4);
        }
        std::memcpy(rdram + ((menu + kMsIds + at * 4u) & 0x1FFFFFFu), &kOnlineMode, 4);
        const uint32_t n = count + 1u;
        std::memcpy(rdram + ((menu + kMsCount) & 0x1FFFFFFu), &n, 4);
        std::fprintf(stderr, "[online] Mode Select at %x: Naruto Online is entry %u of %u (ids:", menu, at, n);
        for (uint32_t i = 0; i < n; ++i)
            std::fprintf(stderr, " %u", msEntry(menu, i));
        std::fprintf(stderr, ") flags=");
        for (uint32_t i = 0; i < 7u; ++i)
            std::fprintf(stderr, "%d%s", static_cast<int32_t>(read32(0x5DC300u + i * 4u)), i < 6u ? "," : "");
        std::fprintf(stderr, "\n");
        writeOnlineLabel();
    }
    void msChoose(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t menu = GPR_U32(ctx, 4);
        const uint32_t cursor = validAddress(menu) ? read32(menu + kMsCursor) : 0xFFFFFFFFu;
        const uint32_t modeId = cursor < kMsMax ? msEntry(menu, cursor) : 0xFFFFFFFFu;
        if (modeId == 0u)
        {
            const uint32_t slotAddr = (menu + kMsIds + cursor * 4u) & 0x1FFFFFFu;
            const uint32_t freeBattleId = 1u;
            const uint32_t masterModeId = 0u;
            std::memcpy(rdram + slotAddr, &freeBattleId, 4);
            g_msChooseOriginal(rdram, ctx, runtime);
            std::memcpy(rdram + slotAddr, &masterModeId, 4);
            const uint32_t afterGp = read32(0x6119D8u);
            const uint32_t afterState = read32(menu + 0x00u);
            if (afterGp == freeBattleId)
                std::memcpy(rdram + (0x6119D8u & 0x1FFFFFFu), &masterModeId, 4);
            // v1.88: keep state advancing cleanly without bouncing back through the mode-select fade.
            if (afterState == 6u && read32(menu + 0xC4u) == 0u)
            {
                const uint32_t nextState = 7u;
                std::memcpy(rdram + ((menu + 0x00u) & 0x1FFFFFFu), &nextState, 4);
            }
            std::fprintf(stderr, "[mm-choose] v%llu Master Mode -> state=%u->%u gp=%u->%u objC8=%x\n",
                         static_cast<unsigned long long>(g_tick), afterState, read32(menu + 0x00u), afterGp, read32(0x6119D8u), read32(menu + 0xC8u));
            return;
        }
        g_msChooseOriginal(rdram, ctx, runtime);
    }
    void msUnavailable(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t menu = GPR_U32(ctx, 4);
        const uint32_t cursor = read32(menu + kMsCursor);
        const uint32_t modeId = cursor < kMsMax ? msEntry(menu, cursor) : 0xFFFFFFFFu;
        const bool ours = menuOnline() && GPR_U32(ctx, 5) == 1u && modeId == kOnlineMode;
        if (!ours)
            std::fprintf(stderr, "[online] msUnavailable pass-through cursor=%u modeId=%u arg5=%u\n", cursor, modeId, GPR_U32(ctx, 5));
        if (ours)
        {
            std::fprintf(stderr, "[online] menu chosen (v%llu)\n", static_cast<unsigned long long>(g_tick));
            hl_game::g_onlineMenu.fetch_add(1, std::memory_order_relaxed);
            if (hl_game::g_menuOnline.load(std::memory_order_relaxed))
            {
                const R5900Context saved = *ctx;
                SET_GPR_U32(ctx, 4, kSoundChosen);
                g_playSoundOriginal(rdram, ctx, runtime);
                *ctx = saved;
                return;
            }
            g_onlineSound = true;
            g_onlineSoundTick = g_tick;
        }
        g_msUnavailableOriginal(rdram, ctx, runtime);
        g_onlineSound = false;
    }
    void playSound(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        if (g_onlineSound && g_onlineSoundTick == g_tick && GPR_U32(ctx, 4) == kSoundRefused)
            SET_GPR_U32(ctx, 4, kSoundChosen);
        g_playSoundOriginal(rdram, ctx, runtime);
    }
    void modeText(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        g_modeTextTick.store(g_tick, std::memory_order_relaxed);
        if (menuOnline() && GPR_U32(ctx, 4) == kOnlineMode)
            if (const uint32_t at = onlineString(0, kOnlineDescription[textLanguage()]))
            {
                SET_GPR_U32(ctx, 2, at);
                ctx->pc = GPR_U32(ctx, 31);
                return;
            }
        g_modeTextOriginal(rdram, ctx, runtime);
    }
    void menuText(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        if (menuOnline() && GPR_U32(ctx, 4) == kUnavailableText)
            if (const uint32_t at = onlineString(1, kOnlineMessage[textLanguage()]))
            {
                SET_GPR_U32(ctx, 2, at);
                ctx->pc = GPR_U32(ctx, 31);
                return;
            }
        g_menuTextOriginal(rdram, ctx, runtime);
    }
    void hookModeSelect(PS2Runtime *runtime)
    {
        const std::pair<uint32_t, uint32_t> sign[] = {{0x395CE0u, 0xAC800004u}, {0x395D04u, 0x2463C300u}, {0x395F30u, 0x24020005u},
                                                      {0x3D1870u, 0x2442A810u}, {0x3D18C0u, 0x2442A830u}, {0x1DD470u, 0x27BDFFD0u}};
        for (const auto &[address, word] : sign)
            if (read32(address) != word)
            {
                std::fprintf(stderr, "[online] not the European Mode Select (%x): no Naruto Online in the menu\n", address);
                return;
            }
        const std::pair<uint32_t, std::pair<PS2Runtime::RecompiledFunction *, PS2Runtime::RecompiledFunction>> hooks[] = {
            {kMsBuildList, {&g_msBuildOriginal, msBuildList}}, {kMsChoose, {&g_msChooseOriginal, msChoose}},
            {kMsUnavailable, {&g_msUnavailableOriginal, msUnavailable}},
            {kModeText, {&g_modeTextOriginal, modeText}},      {kMenuText, {&g_menuTextOriginal, menuText}},
            {kPlaySound, {&g_playSoundOriginal, playSound}}};
        for (const auto &[address, hook] : hooks)
            if ((*hook.first = runtime->lookupFunction(address)) != nullptr)
                runtime->registerFunction(address, hook.second);
        std::fprintf(stderr, "[mm-hook] 0x395DC0 hooked=%d\n", g_msChooseOriginal != nullptr ? 1 : 0);
    }

