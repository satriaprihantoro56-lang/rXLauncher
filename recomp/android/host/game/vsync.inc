    void dmaKick(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t obj = GPR_U32(ctx, 4);
        g_dmaKickOriginal(rdram, ctx, runtime);
        if (dmahLog())
            std::fprintf(stderr, "[dmah] v%llu kick obj %x list %x flag %u CHCR %08x MADR %08x TADR %08x\n", static_cast<unsigned long long>(g_tick), obj,
                         read32(obj + 0x1D0u), dmahFlag(ctx), runtime->memory().readIORegister(0x10009000u), runtime->memory().readIORegister(0x10009010u),
                         runtime->memory().readIORegister(0x10009030u));
    }
    void dmaHandler(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        auto &m = runtime->memory();
        const uint32_t chcr = m.readIORegister(0x10009000u), madr = m.readIORegister(0x10009010u), tadr = m.readIORegister(0x10009030u),
                       asr0 = m.readIORegister(0x10009040u), stat = m.readIORegister(0x1000E010u);
        g_dmaHandlerOriginal(rdram, ctx, runtime);
        if (dmahLog())
            std::fprintf(stderr, "[dmah] v%llu handler CHCR %08x MADR %08x TADR %08x ASR0 %08x STAT %08x -> v0 %d flag %u, now CHCR %08x\n",
                         static_cast<unsigned long long>(g_tick), chcr, madr, tadr, asr0, stat, static_cast<int>(GPR_U32(ctx, 2)), dmahFlag(ctx),
                         m.readIORegister(0x10009000u));
    }
    void dmaPacket(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t pkt = GPR_U32(ctx, 4), asp = GPR_U32(ctx, 6);
        const uint32_t w0 = read32(pkt), w1 = read32(pkt + 4u), w2 = read32(pkt + 8u), w3 = read32(pkt + 12u), cb = read32(pkt + 0x18u);
        g_dmaPacketOriginal(rdram, ctx, runtime);
        if (dmahLog())
            std::fprintf(stderr, "[dmah] v%llu packet %x tag %08x %08x %08x %08x cb %x asp %u -> v0 %d\n", static_cast<unsigned long long>(g_tick), pkt, w0, w1,
                         w2, w3, cb, asp, static_cast<int>(GPR_U32(ctx, 2)));
    }

    void onVsync(PS2Runtime *runtime, uint64_t tick)
    {
        if (g_rdram == nullptr)
        {
            dumpSetup();
            g_rdram = runtime->memory().getRDRAM();
#if defined(HL_WATCH_BUILD)
            hl_watch::g_runtime = runtime;
#endif
            g_cameraOriginal = runtime->lookupFunction(kCameraMatrices);
            if (g_cameraOriginal != nullptr)
                runtime->registerFunction(kCameraMatrices, cameraMatrices);
            if (std::getenv("HL_CAM_LOG") != nullptr && (g_camSetOriginal = runtime->lookupFunction(0x10EED0u)) != nullptr)
                runtime->registerFunction(0x10EED0u, cameraSetScale);
            if (const char *dmah = std::getenv("HL_DMAH_LOG"))
            {
                g_dmahFrom = std::strtoull(dmah, nullptr, 10);
                if ((g_dmaKickOriginal = runtime->lookupFunction(0x107A20u)) != nullptr)
                    runtime->registerFunction(0x107A20u, dmaKick);
                if ((g_dmaHandlerOriginal = runtime->lookupFunction(0x108D10u)) != nullptr)
                    runtime->registerFunction(0x108D10u, dmaHandler);
                if ((g_dmaPacketOriginal = runtime->lookupFunction(0x108F00u)) != nullptr)
                    runtime->registerFunction(0x108F00u, dmaPacket);
            }
            if ((g_mallocOriginal = runtime->lookupFunction(0x17A610u)) != nullptr)
                runtime->registerFunction(0x17A610u, gameMalloc);
            if ((g_callRpcOriginal = runtime->lookupFunction(0x1629E8u)) != nullptr)
                runtime->registerFunction(0x1629E8u, sifCallRpc);
            if ((g_bindRpcOriginal = runtime->lookupFunction(0x162808u)) != nullptr)
                runtime->registerFunction(0x162808u, sifBindRpc);
            g_inputOriginal = runtime->lookupFunction(kFighterInput);
            ::g_hlFightStart = &fightStart;
            if (g_inputOriginal != nullptr)
                runtime->registerFunction(kFighterInput, fighterInput);
            g_sequenceOriginal = runtime->lookupFunction(kSequenceStep);
            if (g_sequenceOriginal != nullptr)
                runtime->registerFunction(kSequenceStep, sequenceStep);
            hookModeSelect(runtime);
            hookOverlay();
            hookCounts();
            hl_fps60::installHooks(runtime);
#if defined(HL_WATCH_BUILD)
            if (const char *f = std::getenv("HL_FREECHECK"))
                g_freeCheck = std::atoi(f);
            const char *listCheck = std::getenv("HL_LISTCHECK");
            if (listCheck != nullptr && listCheck[0] == '2' && (g_listFreeOriginal = runtime->lookupFunction(kListFree)) != nullptr)
            {
                runtime->registerFunction(kListFree, listFree);
                std::fprintf(stderr, "[listfree] checking the lists 0x18DB30 frees\n");
            }
            else if (listCheck != nullptr && (g_appendOriginal = runtime->lookupFunction(kListAppend)) != nullptr)
            {
                runtime->registerFunction(kListAppend, listAppend);
                std::fprintf(stderr, "[list] checking the appends of 0x18D410\n");
            }
            if (g_freeCheck > 0 && (g_freeOriginal = runtime->lookupFunction(kHeapFree)) != nullptr)
            {
                runtime->registerFunction(kHeapFree, heapFree);
                std::fprintf(stderr, "[free] checking the game's frees (0x1181B0)%s\n", g_freeCheck >= 2 ? ", skipping the bad ones" : "");
            }
#endif
            g_padOriginal = runtime->lookupFunction(kPadRead);
            if (g_padOriginal != nullptr)
                runtime->registerFunction(kPadRead, padRead);
            if (const char *t = std::getenv("HL_SP_TAP"))
                g_testTap = std::atoi(t);
            if (const char *t = std::getenv("HL_SP_CPU"))
                g_testCpu = std::atoi(t);
            if (const char *w = std::getenv("HL_CAM_X"))
                hl_game::g_cameraXScale = static_cast<float>(std::atof(w));
        }
        g_tick = tick;
        hl_game::g_vsync.store(static_cast<uint32_t>(tick), std::memory_order_relaxed);
        {
            static bool s_nativeWas = false;
            const bool on = hl_game::g_nativeOn != nullptr && hl_game::g_nativeOn();
            if (on && !s_nativeWas)
                g_area.fetch_add(1u, std::memory_order_relaxed);
            s_nativeWas = on;
        }
        logCounts(tick);
        dumpTick(tick);
        // v2.69: what the screen is set to, every 300 vsyncs, to tell "draws nothing" from "shows the wrong buffer"
        if (tick % 300u == 0u)
        {
            const GSRegisters &g = runtime->memory().gs();
            std::fprintf(stderr, "[layar] v%llu overlay %d pmode %llx smode2 %llx dispfb1 %llx display1 %llx dispfb2 %llx display2 %llx\n",
                         static_cast<unsigned long long>(tick), hl_game::overlay(), static_cast<unsigned long long>(g.pmode),
                         static_cast<unsigned long long>(g.smode2), static_cast<unsigned long long>(g.dispfb1),
                         static_cast<unsigned long long>(g.display1), static_cast<unsigned long long>(g.dispfb2),
                         static_cast<unsigned long long>(g.display2));
        }
        static const bool s_privLog = std::getenv("HL_PRIV_LOG") != nullptr;
        if (s_privLog)
        {
            const GSRegisters &r = runtime->memory().gs();
            const uint64_t now[7] = {r.pmode, r.smode2, r.dispfb1, r.display1, r.dispfb2, r.display2, r.bgcolor};
            static uint64_t s_last[7] = {~0ull, ~0ull, ~0ull, ~0ull, ~0ull, ~0ull, ~0ull};
            if (std::memcmp(now, s_last, sizeof(now)) != 0)
            {
                std::fprintf(stderr, "[priv] v%llu pmode %llx smode2 %llx dispfb1 %llx display1 %llx dispfb2 %llx display2 %llx bgcolor %llx\n",
                             static_cast<unsigned long long>(tick), static_cast<unsigned long long>(now[0]), static_cast<unsigned long long>(now[1]),
                             static_cast<unsigned long long>(now[2]), static_cast<unsigned long long>(now[3]), static_cast<unsigned long long>(now[4]),
                             static_cast<unsigned long long>(now[5]), static_cast<unsigned long long>(now[6]));
                std::memcpy(s_last, now, sizeof(now));
            }
        }
        if (tick % 5u == 0u)
            applyTextId(g_rdram, hl_game::g_textId.load(std::memory_order_relaxed));
        if (hl_game::g_unlockAll.load(std::memory_order_relaxed) && tick % 50u == 0u)
            unlockEverything();
        {
            static std::vector<uint64_t> s_ramAt = [] {
                std::vector<uint64_t> at;
                if (const char *v = std::getenv("HL_RAM_DUMP"))
                    for (const char *p = v; *p;)
                    {
                        char *e;
                        at.push_back(std::strtoull(p, &e, 10));
                        p = *e ? e + 1 : e;
                    }
                return at;
            }();
            static std::vector<std::pair<uint32_t, uint32_t>> s_watch = [] {
                std::vector<std::pair<uint32_t, uint32_t>> w;
                if (const char *v = std::getenv("HL_WATCH"))
                    for (const char *p = v; *p;)
                    {
                        char *e;
                        w.emplace_back(static_cast<uint32_t>(std::strtoul(p, &e, 16)), 0xDEADBEEFu);
                        p = *e ? e + 1 : e;
                    }
                return w;
            }();
            static std::vector<std::pair<uint32_t, uint32_t>> s_poke = [] {
                std::vector<std::pair<uint32_t, uint32_t>> w;
                if (const char *v = std::getenv("HL_POKE"))
                    for (const char *p = v; *p;)
                    {
                        char *e;
                        const uint32_t a = static_cast<uint32_t>(std::strtoul(p, &e, 16));
                        const uint32_t x = *e == '=' ? static_cast<uint32_t>(std::strtoul(e + 1, &e, 16)) : 0u;
                        w.emplace_back(a & 0x1FFFFFCu, x);
                        p = *e ? e + 1 : e;
                    }
                return w;
            }();
            for (const auto &[addr, value] : s_poke)
                std::memcpy(g_rdram + addr, &value, 4);
            for (auto &[addr, last] : s_watch)
                if (const uint32_t now = read32(addr); now != last)
                {
                    std::fprintf(stderr, "[watch] v%llu %07x %08x -> %08x (overlay %d)\n", static_cast<unsigned long long>(tick), addr, last, now, hl_game::overlay());
                    last = now;
                }
            for (uint64_t &at : s_ramAt)
                if (at != 0u && tick >= at)
                {
                    const char *dir = std::getenv("HL_RAM_DUMP_DIR");
                    const std::string base = std::string(dir ? dir : "/sdcard/Android/data/nsun5.port/files") + "/ramdumps";
                    ::mkdir(base.c_str(), 0775);
                    const std::string name = base + "/ram_" + std::to_string(tick) + ".bin";
                    if (FILE *f = std::fopen(name.c_str(), "wb"))
                    {
                        std::fwrite(g_rdram, 1, 32u << 20, f);
                        std::fclose(f);
                    }
                    std::fprintf(stderr, "[ram] v%llu %s\n", static_cast<unsigned long long>(tick), name.c_str());
                    at = 0u;
                }
        }
        if (hl_game::overlay() == 1 && g_bothAlive)
        {
            const int curFight = hl_game::g_fightCount.load(std::memory_order_relaxed);
            const bool roundEnd = read32(kRoundEndPanel) != 0u;
            if (curFight > 0 && g_winnerRecordedFight != curFight &&
                ((g_fighterTick != 0u && tick - g_fighterTick < 150u) || ougiOnScreen() || roundEnd))
            {
                if (validAddress(g_p1Fighter))
                {
                    const float hp1 = readf(g_p1Fighter + 0x6Cu);
                    if (hp1 >= -0.05f && hp1 <= 1.5f)
                        g_p1Hp = hp1;
                }
                if (validAddress(g_p2Fighter))
                {
                    const float hp2 = readf(g_p2Fighter + 0x6Cu);
                    if (hp2 >= -0.05f && hp2 <= 1.5f)
                        g_p2Hp = hp2;
                }
                checkFightWinner(roundEnd);
            }
        }
        if (hl_game::g_wideCameraOut != nullptr)
            hl_game::g_wideCameraOut(wideCamera());
        {
            static bool s_stretchWas = false;
            // Gambar WINNER muncul SETELAH panel akhir ronde hilang (log v1.81: panel 7373-7801, overlay
            // baru ganti di 8625), jadi ditahan sampai fight baru atau pindah overlay.
            static bool s_latched = false;
            if (hl_game::overlay() != 1)
                s_latched = false;
            else if (read32(kRoundEndPanel) != 0u)
                s_latched = true;
            else if (wideCamera())
                s_latched = false;
            const bool stretch = s_latched;
            if (stretch != s_stretchWas)
                std::fprintf(stderr, "[winner] v%llu tarik penuh %s\n", static_cast<unsigned long long>(tick), stretch ? "ON" : "OFF");
            s_stretchWas = stretch;
            if (hl_game::g_stretchOut != nullptr)
                hl_game::g_stretchOut(stretch);
        }
        if (hl_game::g_liveFight != nullptr)
            hl_game::g_liveFight(hl_game::overlay() == 1 && g_fighterTick != 0u && tick - g_fighterTick <= 30u && !ougiOnScreen());
        static const bool s_spLog = std::getenv("HL_SP_LOG") != nullptr;
        if (s_spLog && tick % 50u == 0u && hl_game::overlay() == 1)
            std::fprintf(stderr, "[sp] v%llu ages: fighter %lld ougi %lld, on screen %d, scene %d\n", static_cast<unsigned long long>(tick),
                         g_fighterTick ? static_cast<long long>(tick - g_fighterTick) : -1ll, g_ougiTick ? static_cast<long long>(tick - g_ougiTick) : -1ll,
                         ougiOnScreen() ? 1 : 0, hl_game::scene());
        const uint32_t gfx = read32(kGfxPointer);
        if (gfx != 0u)
        {
            static const uint64_t s_divFrom = std::getenv("HL_GFX_DIV_FROM") ? std::strtoull(std::getenv("HL_GFX_DIV_FROM"), nullptr, 10) : 0u;
            hl_fps60::onVsync(g_rdram, gfx, hl_game::overlay(), tick, s_divFrom, g_divider, runtime,
                              hl_game::overlay() == 1 && g_fighterTick != 0u && tick - g_fighterTick <= 30u && !ougiOnScreen(),
                               hl_game::overlay() == 2 && g_advFreeTick != 0u && tick - g_advFreeTick < 10u &&
                                   (g_advTalkTick == 0u || tick - g_advTalkTick > 60u));
            static int s_lastOvl = -1;
            const int curOvl = hl_game::overlay();
            if (curOvl != s_lastOvl)
            {
                s_lastOvl = curOvl;
                std::fprintf(stderr, "[hl_game] v%llu overlay changed -> %d (raw id=%u)\n", static_cast<unsigned long long>(tick), curOvl,
                             std::memcmp(g_rdram + kOverlayBase, "MWo3", 4) == 0 ? read32(kOverlayBase + 4u) : 0u);
            }
            if (tick % 500u == 0u)
                std::fprintf(stderr, "[hl_game] v%llu gfx divider %u overlay %u\n", static_cast<unsigned long long>(tick), g_rdram[(gfx + 1u) & 0x1FFFFFFu], curOvl);
            const uint32_t msMenu = g_modeSelectObj.load(std::memory_order_relaxed);
            if (msMenu != 0u && validAddress(msMenu))
            {
                const uint32_t msState = read32(msMenu + 0x00u);
                const uint32_t msCnt = read32(msMenu + kMsCount);
                const uint32_t msCur = read32(msMenu + kMsCursor);
                const uint32_t msId = msCur < kMsMax ? msEntry(msMenu, msCur) : 0xFFFFFFFFu;
                const uint32_t rawId = std::memcmp(g_rdram + kOverlayBase, "MWo3", 4) == 0 ? read32(kOverlayBase + 4u) : 0u;
                static uint32_t s_lastState = 0xDEADBEEFu, s_lastCnt = 0xDEADBEEFu, s_lastCur = 0xDEADBEEFu, s_lastId = 0xDEADBEEFu, s_lastRaw = 0xDEADBEEFu;
                if (msState != s_lastState || msCnt != s_lastCnt || msCur != s_lastCur || msId != s_lastId || rawId != s_lastRaw)
                {
                    s_lastState = msState;
                    s_lastCnt = msCnt;
                    s_lastCur = msCur;
                    s_lastId = msId;
                    s_lastRaw = rawId;
                    (void)msMenu; // log dibuang: membanjiri logcat tiap 2 frame
                }
                static uint64_t s_state6Start = 0u;
                static bool s_state6Dumped = false;
                if (msState == 6u && msId == 0u && curOvl == 1)
                {
                    if (s_state6Start == 0u) s_state6Start = tick;
                    if (!s_state6Dumped && tick - s_state6Start >= 60u)
                    {
                        s_state6Dumped = true;
                        std::fprintf(stderr, "[mm-stall] v%llu state=6 gp=%u msgId=%u obj0=%x obj4=%u obj24=%u objC4=%u objC8=%x\n",
                                     static_cast<unsigned long long>(tick), read32(0x6119D8u), read32(msMenu + 0xC4u),
                                     read32(msMenu), read32(msMenu + 4u), read32(msMenu + 0x24u),
                                     read32(msMenu + 0xC4u), read32(msMenu + 0xC8u));
                    }
                }
                else
                {
                    s_state6Start = 0u;
                    s_state6Dumped = false;
                }
            }
        }
        // v2.71: never faster than real time. Loading screens and the start of a film draw so little that the
        // vsyncs ran at 200-300 a second: logos flashed by and the pictures got ahead of the sound.
        // HL_REALTIME=0: the old way. Online keeps its own pacing.
        {
            static const bool s_cap = [] { const char *e = std::getenv("HL_REALTIME"); return e == nullptr || e[0] != '0'; }();
            static std::chrono::steady_clock::time_point s_due{};
            if (s_cap && !hl_online::active())
            {
                constexpr std::chrono::microseconds kField(16683); // NTSC, 59.94 Hz
                const auto now = std::chrono::steady_clock::now();
                s_due += kField;
                if (s_due < now - kField || s_due > now + 2 * kField) // start, a stall or a pause: no catching up
                    s_due = now;
                else if (s_due > now)
                    std::this_thread::sleep_until(s_due);
            }
        }
        while (hl_game::g_paused.load(std::memory_order_acquire) != 0)
            std::this_thread::sleep_for(std::chrono::milliseconds(10));
    }

    void (*g_prevVsync)(PS2Runtime *, uint64_t) = nullptr;
