    void padRead(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t pad = GPR_U32(ctx, 4);
        const uint32_t gfx = read32(kGfxPointer);
        const uint32_t index = (pad - gfx - 0x1Cu) / 0x78u;
        const bool known = index < 2u && pad == gfx + 0x1Cu + index * 0x78u;
        if (known && g_padAdded[index] != 0u)
        {
            const uint32_t held = read32(pad + kPadCurrent) & ~g_padAdded[index];
            std::memcpy(rdram + pad + kPadCurrent, &held, 4);
            g_padAdded[index] = 0u;
        }
        g_padOriginal(rdram, ctx, runtime);
        if (!known || !hl_game::g_specialOn.load(std::memory_order_relaxed))
            return;
        const uint32_t mask = hl_game::g_specialMask.load(std::memory_order_relaxed);
        uint32_t pressed = read32(pad + kPadPressed);
        uint32_t current = read32(pad + kPadCurrent);
        static uint64_t s_once = std::getenv("HL_SP_ONCE") ? std::strtoull(std::getenv("HL_SP_ONCE"), nullptr, 10) : 0u;
        if (s_once != 0u && g_tick >= s_once && index == 0u && g_fighters[0] != 0u && read16(g_fighters[0] + kFighterAction) == 0u)
        {
            s_once = 0u;
            pressed |= mask;
            current |= mask;
            g_padAdded[index] |= mask;
            std::memcpy(rdram + pad + kPadPressed, &pressed, 4);
            std::memcpy(rdram + pad + kPadCurrent, &current, 4);
        }
        if (g_testTap > 0 && index == 0u && g_tick >= 5700u && g_tick % static_cast<uint64_t>(g_testTap) < 2u)
        {
            pressed |= mask;
            current |= mask;
            g_padAdded[index] |= mask;
        }
        if ((current & kPadDirections) != 0u)
            g_padDirTick[index] = g_tick;
        const bool tapped = (pressed & mask) != 0u;
        if (tapped)
        {
            g_padTapped[index] = 1u;
            g_padSpecialDown[index] = 1u;
            g_padSpecialTick[index] = g_tick;
        }
        else if (g_padSpecialTick[index] != g_tick)
        {
            g_padTapped[index] = 0u;
            g_padSpecialDown[index] = 0u;
        }
        g_padSynthetic[index] = 0u;
        if (!ougiOnScreen())
        {
            g_padCredit[index] = 0;
            if (g_testTap > 0 && index == 0u)
            {
                std::memcpy(rdram + pad + kPadPressed, &pressed, 4);
                std::memcpy(rdram + pad + kPadCurrent, &current, 4);
            }
            return;
        }
        if (tapped)
            g_padCredit[index] += hl_game::g_mashPercent.load(std::memory_order_relaxed);
        if (g_padCredit[index] >= 100)
        {
            g_padCredit[index] -= 100;
            const uint32_t answer = attackBit(index);
            g_padAdded[index] |= answer & ~current;
            g_padSynthetic[index] = answer & ~pressed;
            pressed |= answer;
            current |= answer;
            const uint32_t repeat = read32(pad + kPadRepeat) | answer;
            std::memcpy(rdram + pad + kPadRepeat, &repeat, 4);
            static const bool s_log = std::getenv("HL_SP_LOG") != nullptr;
            if (s_log)
                std::fprintf(stderr, "[sp] v%llu pad %u answer (credit %d)\n", static_cast<unsigned long long>(g_tick), index, g_padCredit[index]);
        }
        std::memcpy(rdram + pad + kPadPressed, &pressed, 4);
        std::memcpy(rdram + pad + kPadCurrent, &current, 4);
    }

    void special(uint32_t f)
    {
        static const uint32_t kJutsu[] = {kInChakra, kInChakra, 0u, kInAttack, kInAttack, 0u};
        constexpr int kOugiLength = 9;
        const int slot = fighterSlot(f);
        Sequence &q = g_sequence[slot];
        const uint32_t controller = read32(f + kFighterController);
        bool start = false;
        if (validAddress(controller) && humanFighter(f) && hl_game::g_specialOn.load(std::memory_order_relaxed))
        {
            const uint32_t pad = read32(controller + 0x64u);
            const uint32_t gfx = read32(kGfxPointer);
            const uint32_t index = (pad - gfx - 0x1Cu) / 0x78u;
            if (index < 2u && pad == gfx + 0x1Cu + index * 0x78u && g_padTapped[index] != 0u)
            {
                g_padTapped[index] = 0u;
                const uint32_t mask = hl_game::g_specialMask.load(std::memory_order_relaxed);
                const uint32_t action = read16(f + kFighterAction);
                const bool recentDir = g_padDirTick[index] != 0u && (g_tick - g_padDirTick[index] <= 10u);
                const bool plain = mask != kPadCircle || ((read32(pad + kPadCurrent) & kPadDirections) == 0u && !recentDir);
                start = q.step < 0 && (action == 0u || (action == 1u && mask != kPadCircle)) && plain && readf(f + kFighterChakra) >= static_cast<float>(kChakraTap);
            }
        }
        else if (g_testCpu > 0 && !humanFighter(f) && q.step < 0 && g_tick >= g_nextCpu && read16(f + kFighterAction) == 0u && readf(f + kFighterChakra) >= 10.0f)
        {
            g_nextCpu = g_tick + g_testCpu;
            start = true;
        }
        uint32_t word = read32(f + kFighterWord);
        if (start)
        {
            q.step = 0;
            q.length = readf(f + kFighterChakra) >= static_cast<float>(2u * kChakraTap) ? kOugiLength : 6;
            q.chakra = readf(f + kFighterChakra);
            static const bool s_log = std::getenv("HL_SP_LOG") != nullptr;
            if (s_log)
                std::fprintf(stderr, "[sp] v%llu fighter %x %s, chakra %.1f\n", static_cast<unsigned long long>(g_tick), f, q.length != 6 ? "ougi" : "jutsu", q.chakra);
        }
        if (q.step < 0)
            return;
        const uint32_t curAction = read16(f + kFighterAction);
        if ((q.step > 0 && curAction != 0u && curAction != 1u && curAction != 8u) ||
            (q.step == 2 && readf(f + kFighterChakra) >= q.chakra))
        {
            q.step = -1;
            return;
        }
        const int t = q.length - q.step;
        const uint32_t bits = q.length == 6 ? kJutsu[q.step] : (q.step < 2 || (t <= 5 && t >= 4)) ? kInChakra : (t <= 3 && t >= 2) ? kInAttack : 0u;
        word |= bits;
        std::memcpy(g_rdram + f + kFighterWord, &word, 4);
        if (++q.step >= q.length)
            q.step = -1;
    }

    void cpuHealthRoute(uint32_t f)
    {
        struct At
        {
            uint64_t at;
            uint32_t fight;
        };
        static std::vector<At> s_at;
        static size_t s_next = 0;
        static bool s_read = false;
        if (!s_read)
        {
            s_read = true;
            if (const char *v = std::getenv("HL_CPU_HP"))
                for (const char *c = v; *c != 0;)
                {
                    At a{0u, 0u};
                    char *end = nullptr;
                    if (*c == '@')
                    {
                        a.fight = static_cast<uint32_t>(std::strtoul(c + 1, &end, 10));
                        if (*end == '+')
                            a.at = std::strtoull(end + 1, &end, 10);
                    }
                    else
                    {
                        a.at = std::strtoull(c, &end, 10);
                        if (end == c)
                            break;
                    }
                    s_at.push_back(a);
                    c = *end == ',' ? end + 1 : end;
                }
        }
        while (s_next < s_at.size() && s_at[s_next].fight != 0u && fightStart(s_at[s_next].fight + 1u) != 0u)
            ++s_next;
        if (s_next >= s_at.size() || (read32(f + kFighterKind) & 0x1E0u) == 0u)
            return;
        uint64_t due = s_at[s_next].at;
        if (s_at[s_next].fight != 0u)
        {
            const uint64_t start = fightStart(s_at[s_next].fight);
            if (start == 0u)
                return;
            due += start;
        }
        if (g_tick < due)
            return;
        const float hp = 0.0115f;
        std::memcpy(g_rdram + f + 0x6Cu, &hp, 4);
        std::fprintf(stderr, "[route] v%llu CPU fighter 0x%x: health %.4f\n", static_cast<unsigned long long>(g_tick), f, hp);
        ++s_next;
    }

    void fighterInput(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t f = GPR_U32(ctx, 4);
        g_inputOriginal(rdram, ctx, runtime);
        noteFightStart();
        {
            const uint16_t kind = read16(f + kFighterKind);
            const uint32_t cid = read32(f + 0x68u);
            const float hp = readf(f + 0x6Cu);
            const bool isHuman = humanFighter(f);
            int playerIdx = -1;
            if (isHuman)
            {
                const uint32_t ctrl = read32(f + kFighterController);
                const uint32_t gfx = read32(kGfxPointer);
                if (validAddress(ctrl) && validAddress(gfx))
                {
                    const uint32_t pad = read32(ctrl + 0x64u);
                    const uint32_t idx = (pad - gfx - 0x1Cu) / 0x78u;
                    if (idx < 2u && pad == gfx + 0x1Cu + idx * 0x78u)
                        playerIdx = static_cast<int>(idx);
                }
                if (playerIdx < 0)
                    playerIdx = (kind & 1u) == 0u ? 0 : 1;
            }
            else
            {
                const int guess = (kind & 1u) == 0u ? 0 : 1;
                if ((guess == 0 && !g_p1Human) || (guess == 1 && !g_p2Human))
                    playerIdx = guess;
            }
            if (playerIdx == 0)
            {
                if (isHuman)
                    g_p1Human = true;
                g_p1Fighter = f;
                if (cid > 0u && cid < 256u)
                    hl_game::g_p1CharId.store(static_cast<int>(cid), std::memory_order_relaxed);
                g_p1Hp = hp;
            }
            else if (playerIdx == 1)
            {
                if (isHuman)
                    g_p2Human = true;
                g_p2Fighter = f;
                if (cid > 0u && cid < 256u)
                    hl_game::g_p2CharId.store(static_cast<int>(cid), std::memory_order_relaxed);
                g_p2Hp = hp;
            }
            checkFightWinner(false);
        }
        {
            // Auto-record once per session (1 window = 250 samples ~10s), then shut off completely.
            // No hl_env.txt editing needed.
            static uint32_t s_probeWindows = 0u;
            static hl_fpsprobe::State s_state;
            static uint64_t s_tick = 0u;
            if (s_probeWindows < 1u && f == g_p1Fighter && g_tick != s_tick && validAddress(f) && f < 0x1F00000u - hl_fpsprobe::kBytes)
            {
                s_tick = g_tick;
                const uint32_t prevSamples = s_state.samples;
                hl_fpsprobe::sample(s_state, f, g_rdram + f, stderr);
                if (prevSamples > 0u && s_state.samples == 0u)
                    ++s_probeWindows;
            }
        }
        {
            static const bool s_spLog = std::getenv("HL_SP_LOG") != nullptr;
            if (s_spLog && humanFighter(f) && g_tick % 25u < 2u && g_tick != g_fighterTick)
                std::fprintf(stderr, "[sp] v%llu human fighter 0x%x chakra %.1f action %u move 0x%x\n", static_cast<unsigned long long>(g_tick), f,
                             static_cast<double>(readf(f + kFighterChakra)), read16(f + kFighterAction), read32(f + kFighterMove));
        }
        if (f == g_p1Fighter && validAddress(f) && f < 0x1F00000u - 0x600u)
            diagFight(f, g_rdram + f, g_tick);
        g_fighterTick = g_tick;
        if (readf(f + 0x6Cu) <= 0.0f)
            g_koTick = g_tick;
        hl_fps60::onFighterTick(g_rdram, f, g_tick);
        special(f);
        cpuHealthRoute(f);
        static const uint64_t s_p1At = std::getenv("HL_P1_HP") ? std::strtoull(std::getenv("HL_P1_HP"), nullptr, 10) : 0u;
        static uint32_t s_p1Done[4] = {};
        if (s_p1At != 0u && g_tick >= s_p1At && s_p1Done[0] != f && s_p1Done[1] != f && s_p1Done[3] == 0u)
        {
            for (uint32_t &d : s_p1Done)
                if (d == 0u) { d = f; break; }
            const float hp = std::getenv("HL_P1_HP_VAL") ? static_cast<float>(std::atof(std::getenv("HL_P1_HP_VAL"))) : 0.12f;
            std::memcpy(g_rdram + f + 0x6Cu, &hp, 4);
            std::fprintf(stderr, "[route] v%llu fighter 0x%x (kind %x): health %.2f\n", static_cast<unsigned long long>(g_tick), f, read32(f + kFighterKind), hp);
        }
        static const bool s_trace = std::getenv("HL_FTRACE") != nullptr;
        if (!s_trace)
            return;
        static uint32_t s_f[4];
        static uint32_t s_last[4][8];
        int i = 0;
        for (; i < 4 && s_f[i] != f && s_f[i] != 0u; ++i) {}
        if (i == 4)
            return;
        if (s_f[i] == 0u)
        {
            s_f[i] = f;
            std::fprintf(stderr, "[ft] fighter %d @%x f60 %08x moves %x n %d\n", i, f, read32(f + 0x60u), read32(f + 0xA54u), static_cast<int16_t>(read16(f + 0xA38u)));
            const uint32_t t = read32(f + 0xA54u);
            const int n = static_cast<int16_t>(read16(f + 0xA38u));
            for (int m = 0; t != 0u && m < n && m < 64; ++m)
            {
                const uint32_t e = t + m * 0x54u;
                std::fprintf(stderr, "[ft]  move %d fl %08x %08x nx %d %08x cost %.1f\n", m, read32(e + 0x10u), read32(e + 0x14u), static_cast<int8_t>(g_rdram[e + 0x18u]), read32(e + 0x1Cu), readf(e + 0x20u));
            }
        }
        const uint32_t mv = read32(f + 0xA4Cu);
        const uint32_t v[8] = {read16(f + 0x18Eu), read16(f + 0x190u), read32(f + 0x338u) & 0xFFFFFF00u, read32(f + 0xB00u), mv, read16(f + 0xB08u), static_cast<uint32_t>(readf(f + 0x70u) / 5.0f), read32(f + 0x254u)};
        if (std::memcmp(v, s_last[i], sizeof(v)) != 0)
        {
            const uint32_t gfx = read32(kGfxPointer);
            std::fprintf(stderr, "[ft] v%llu f%d act %x %x in %08x b00 %x b08 %x chakra %.1f 254 %x mv %x fl %08x pad %08x %08x hp %d %d\n", static_cast<unsigned long long>(g_tick), i, v[0], v[1], read32(f + 0x338u), v[3], v[5], readf(f + 0x70u), v[7], mv,
                         mv ? read32(mv + 0x10u) : 0u, read32(gfx + 0x80u), read32(gfx + 0x84u), static_cast<int16_t>(read16(f + 0x324u)), static_cast<int16_t>(read16(f + 0x9F6u)));
            std::memcpy(s_last[i], v, sizeof(v));
        }
    }

    enum class DumpBy { Vsync, FightStart, OugiHuman, OugiCpu };
