    void checkFightWinner(bool roundEndPanel)
    {
        const int curFight = hl_game::g_fightCount.load(std::memory_order_relaxed);
        if (curFight <= 0)
            return;
        if (g_p1Hp > 0.05f && g_p1Hp <= 1.5f && g_p2Hp > 0.05f && g_p2Hp <= 1.5f)
            g_bothAlive = true;
        if (!g_bothAlive || g_winnerRecordedFight == curFight)
            return;
        if (g_p1Hp >= -0.05f && g_p1Hp <= 0.001f && g_p2Hp > 0.001f && g_p2Hp <= 1.5f)
        {
            g_winnerRecordedFight = curFight;
            hl_game::g_lastWinner.store(2, std::memory_order_release);
            hl_game::g_lastWinFight.store(curFight, std::memory_order_release);
            std::fprintf(stderr, "[ranked] fight %d KO: P2 wins (p1Hp=%.4f p2Hp=%.4f)\n", curFight, g_p1Hp, g_p2Hp);
        }
        else if (g_p2Hp >= -0.05f && g_p2Hp <= 0.001f && g_p1Hp > 0.001f && g_p1Hp <= 1.5f)
        {
            g_winnerRecordedFight = curFight;
            hl_game::g_lastWinner.store(1, std::memory_order_release);
            hl_game::g_lastWinFight.store(curFight, std::memory_order_release);
            std::fprintf(stderr, "[ranked] fight %d KO: P1 wins (p1Hp=%.4f p2Hp=%.4f)\n", curFight, g_p1Hp, g_p2Hp);
        }
        else if (roundEndPanel && g_p1Hp >= -0.05f && g_p1Hp <= 1.5f && g_p2Hp >= -0.05f && g_p2Hp <= 1.5f)
        {
            if (g_p1Hp > g_p2Hp + 0.002f)
            {
                g_winnerRecordedFight = curFight;
                hl_game::g_lastWinner.store(1, std::memory_order_release);
                hl_game::g_lastWinFight.store(curFight, std::memory_order_release);
                std::fprintf(stderr, "[ranked] fight %d round-end: P1 wins (p1Hp=%.4f p2Hp=%.4f)\n", curFight, g_p1Hp, g_p2Hp);
            }
            else if (g_p2Hp > g_p1Hp + 0.002f)
            {
                g_winnerRecordedFight = curFight;
                hl_game::g_lastWinner.store(2, std::memory_order_release);
                hl_game::g_lastWinFight.store(curFight, std::memory_order_release);
                std::fprintf(stderr, "[ranked] fight %d round-end: P2 wins (p1Hp=%.4f p2Hp=%.4f)\n", curFight, g_p1Hp, g_p2Hp);
            }
        }
    }

    void noteFightStart()
    {
        static const uint64_t s_gap = std::getenv("HL_FIGHT_GAP") ? std::strtoull(std::getenv("HL_FIGHT_GAP"), nullptr, 10) : 1500u;
        const uint64_t live = g_fighterTick > g_ougiTick ? g_fighterTick : g_ougiTick;
        if (live != 0u && g_tick - live <= s_gap)
            return;
        g_fightStarts.push_back(g_tick);
        g_p1Fighter = 0u;
        g_p2Fighter = 0u;
        g_p1Human = false;
        g_p2Human = false;
        g_p1Hp = -1.0f;
        g_p2Hp = -1.0f;
        g_bothAlive = false;
        hl_game::g_fightCount.store(static_cast<int>(g_fightStarts.size()), std::memory_order_release);
        std::fprintf(stderr, "[route] v%llu fight %zu begins\n", static_cast<unsigned long long>(g_tick), g_fightStarts.size());
    }

    bool ougiOnScreen();
