    struct DumpScene
    {
        const char *name;
        DumpBy by;
        uint64_t at;
        int overlayNeeded;
    };
    const DumpScene kDumpScenes[] = {
        {"logos", DumpBy::Vsync, 1200u, 0},         {"filme", DumpBy::Vsync, 2000u, 0},
        {"titulo", DumpBy::Vsync, 3000u, 0},        {"menu", DumpBy::Vsync, 3800u, 0},
        {"selecao", DumpBy::Vsync, 4700u, 0},       {"luta_inicio", DumpBy::FightStart, 0u, 1},
        {"ougi_jogador", DumpBy::OugiHuman, 0u, 1}, {"ougi_cpu", DumpBy::OugiCpu, 0u, 1},
        {"ko", DumpBy::Vsync, 7880u, 1},            {"winner", DumpBy::Vsync, 8540u, 0},
        {"resultado", DumpBy::Vsync, 8950u, 0},     {"campanha_vila", DumpBy::Vsync, 8150u, 2},
        {"campanha_cortina", DumpBy::Vsync, 9080u, 2},
    };

    struct DumpWanted
    {
        DumpScene scene;
        bool done;
        bool vif;
    };
    std::vector<DumpWanted> g_dumpWanted;
    int g_dumpFrames = 300, g_vifDumpFrames = 300;
    std::string g_dumpDevice;

    void dumpSetup()
    {
        const char *gsList = std::getenv("HL_GS_DUMP");
        const char *vifList = std::getenv("HL_VIF_DUMP");
        if ((gsList == nullptr || gsList[0] == '\0') && (vifList == nullptr || vifList[0] == '\0'))
            return;
        if (const char *f = std::getenv("HL_GS_DUMP_FRAMES"))
            g_dumpFrames = std::max(1, std::atoi(f));
        if (const char *f = std::getenv("HL_VIF_DUMP_FRAMES"))
            g_vifDumpFrames = std::max(1, std::atoi(f));
        if (const char *d = std::getenv("HL_GS_DUMP_DEVICE"); d != nullptr && d[0] != '\0')
            g_dumpDevice = d;
        else
        {
#if defined(__ANDROID__)
            char model[PROP_VALUE_MAX] = {};
            __system_property_get("ro.product.model", model);
#else
            const char model[] = "pc";
#endif
            for (const char *c = model; *c; ++c)
                g_dumpDevice += std::isalnum(static_cast<unsigned char>(*c)) ? static_cast<char>(std::tolower(static_cast<unsigned char>(*c))) : '_';
            if (g_dumpDevice.empty())
                g_dumpDevice = "android";
        }
        for (int vif = 0; vif < 2; ++vif)
        {
            const char *list = vif ? vifList : gsList;
            if (list == nullptr)
                continue;
            std::string text = list;
            size_t pos = 0;
            while (pos <= text.size())
            {
                const size_t comma = std::min(text.find(',', pos), text.size());
                std::string item = text.substr(pos, comma - pos);
                pos = comma + 1;
                if (item.empty())
                    continue;
                uint64_t at = 0u;
                const size_t atSign = item.find('@');
                if (atSign != std::string::npos)
                {
                    at = std::strtoull(item.c_str() + atSign + 1, nullptr, 10);
                    item.resize(atSign);
                }
                bool known = false;
                for (const DumpScene &s : kDumpScenes)
                    if (item == s.name)
                    {
                        DumpWanted w{s, false, vif != 0};
                        if (at != 0u)
                        {
                            w.scene.by = DumpBy::Vsync;
                            w.scene.at = at;
                        }
                        g_dumpWanted.push_back(w);
                        known = true;
                    }
                if (!known)
                    std::fprintf(stderr, "[gsdump] unknown scene '%s'\n", item.c_str());
            }
        }
        std::fprintf(stderr, "[gsdump] %zu scenes (GS %d vsyncs each into %s, VIF %d into %s), device %s\n", g_dumpWanted.size(), g_dumpFrames,
                     hl_game::g_gsDumpDir.c_str(), g_vifDumpFrames, hl_game::g_vifDumpDir.c_str(), g_dumpDevice.c_str());
    }

    int ougiBy()
    {
        int who = 0;
        for (int i = 0; i < 4; ++i)
        {
            const uint32_t f = g_fighters[i];
            if (!validAddress(f))
                continue;
            const uint32_t move = read32(f + kFighterMove);
            if (read16(f + kFighterAction) == 8u && validAddress(move) && (read32(move + 0x10u) & kMoveOugi) != 0u)
                who |= humanFighter(f) ? 1 : 2;
        }
        return who;
    }

    void dumpTick(uint64_t tick)
    {
        if (g_dumpWanted.empty())
            return;
        const int mode = hl_game::overlay();
        const int ougi = mode == 1 ? ougiBy() : 0;
        const bool fighting = mode == 1 && g_fighterTick != 0u && tick - g_fighterTick < 2u;
        for (DumpWanted &w : g_dumpWanted)
        {
            if (w.done)
                continue;
            bool now = false;
            switch (w.scene.by)
            {
            case DumpBy::Vsync: now = tick >= w.scene.at; break;
            case DumpBy::FightStart: now = fighting; break;
            case DumpBy::OugiHuman: now = (ougi & 1) != 0; break;
            case DumpBy::OugiCpu: now = (ougi & 2) != 0; break;
            }
            if (!now)
                continue;
            w.done = true;
            if (w.scene.overlayNeeded != 0 && mode != w.scene.overlayNeeded)
            {
                std::fprintf(stderr, "[gsdump] v%llu %s skipped: overlay %d, not %d (another route?)\n", static_cast<unsigned long long>(tick), w.scene.name, mode,
                             w.scene.overlayNeeded);
                continue;
            }
            if (w.vif)
            {
                const std::string base = hl_game::g_vifDumpDir + "/" + g_dumpDevice + "_" + w.scene.name;
                std::fprintf(stderr, "[vifdump] v%llu %s (%s) overlay %d scene %d -> %s.vif/.gif, %d vsyncs\n", static_cast<unsigned long long>(tick),
                             w.scene.name, w.scene.by == DumpBy::Vsync ? "route vsync" : "detector", mode, hl_game::scene(), base.c_str(), g_vifDumpFrames);
                hl_vifdump::start(base.c_str(), w.scene.name, g_dumpDevice.c_str(), tick, g_vifDumpFrames);
                continue;
            }
            const std::string base = hl_game::g_gsDumpDir + "/" + g_dumpDevice + "_" + w.scene.name;
            std::fprintf(stderr, "[gsdump] v%llu %s (%s) overlay %d scene %d -> %s.gs.zst, %d vsyncs\n", static_cast<unsigned long long>(tick), w.scene.name,
                         w.scene.by == DumpBy::Vsync ? "route vsync" : "detector", mode, hl_game::scene(), base.c_str(), g_dumpFrames);
            if (hl_game::g_gsDump != nullptr)
                hl_game::g_gsDump(base.c_str(), g_dumpFrames);
            else
                std::fprintf(stderr, "[gsdump] libnsun5port has no Nsun5Gsx_GsDump: nothing recorded\n");
        }
    }

    PS2Runtime::RecompiledFunction g_dmaKickOriginal = nullptr, g_dmaHandlerOriginal = nullptr, g_dmaPacketOriginal = nullptr;
    int g_dmahLines = 0;
    uint64_t g_dmahFrom = 0;
    bool dmahLog() { return g_tick >= g_dmahFrom && g_dmahLines++ < 400; }
    uint32_t dmahFlag(R5900Context *ctx) { return g_rdram[(GPR_U32(ctx, 28) - 0x3F0u) & 0x1FFFFFFu]; }
