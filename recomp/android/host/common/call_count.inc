    void countCall(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        ++g_countCalls[I];
        const uint32_t ra = GPR_U32(ctx, 31);
        g_countOriginal[I](rdram, ctx, runtime);
        if (g_chgAddress != 0u)
        {
            uint32_t now;
            std::memcpy(&now, rdram + g_chgAddress, 4);
            if (now != g_chgLast)
            {
                std::fprintf(stderr, "[fnchg] v%llu fn %x (ra %x): %08x -> %08x\n", static_cast<unsigned long long>(g_tick), g_countAddress[I], ra, g_chgLast, now);
                g_chgLast = now;
            }
        }
    }
    template <int... I>
    constexpr std::array<PS2Runtime::RecompiledFunction, sizeof...(I)> countCalls(std::integer_sequence<int, I...>) { return {&countCall<I>...}; }
    void hookCounts()
    {
        static bool s_done = false;
        const char *list = std::getenv("HL_FNCOUNT");
        if (s_done || list == nullptr || &nsun5_adv_table == nullptr)
            return;
        s_done = true;
        static constexpr auto kCalls = countCalls(std::make_integer_sequence<int, kCountMax>{});
        if (const char *c = std::getenv("HL_FNCHG"))
            g_chgAddress = static_cast<uint32_t>(std::strtoul(c, nullptr, 16)) & 0x1FFFFFFu;
        const bool btl = std::strstr(list, "btl") != nullptr && &nsun5_btl_table != nullptr;
        const bool elf = std::strstr(list, "elf") != nullptr;
        if (btl || elf)
        {
            std::unordered_map<PS2Runtime::RecompiledFunction, int> seen;
            auto wrap = [&](PS2Runtime::RecompiledFunction *table, uint32_t base, uint32_t slots) {
                for (uint32_t slot = 0; slot < slots; ++slot)
                    if (table[slot] != nullptr)
                    {
                        auto [it, fresh] = seen.try_emplace(table[slot], g_countUsed);
                        if (fresh)
                        {
                            if (g_countUsed >= kCountMax)
                                break;
                            g_countOriginal[g_countUsed] = table[slot];
                            g_countAddress[g_countUsed] = base + slot * 4u;
                            ++g_countUsed;
                        }
                        table[slot] = kCalls[it->second];
                    }
            };
            if (btl)
                wrap(nsun5_btl_table, nsun5_btl_base, nsun5_btl_slots);
            if (elf)
                wrap(g_ps2RecompiledFunctionTable, g_ps2RecompiledFunctionTableBase, g_ps2RecompiledFunctionTableSlotCount);
            std::fprintf(stderr, "[fn] counting %d functions (%s%s)\n", g_countUsed, btl ? "BTL " : "", elf ? "ELF" : "");
            return;
        }
        if (std::strcmp(list, "all") == 0)
        {
            for (uint32_t slot = 0; slot < nsun5_adv_slots && g_countUsed < kCountMax; ++slot)
                if (nsun5_adv_table[slot] != nullptr)
                {
                    g_countOriginal[g_countUsed] = nsun5_adv_table[slot];
                    g_countAddress[g_countUsed] = nsun5_adv_base + slot * 4u;
                    nsun5_adv_table[slot] = kCalls[g_countUsed];
                    ++g_countUsed;
                }
            list = "";
        }
        for (const char *p = list; *p && g_countUsed < kCountMax;)
        {
            char *e;
            const uint32_t addr = static_cast<uint32_t>(std::strtoul(p, &e, 16));
            p = *e ? e + 1 : e;
            const uint32_t slot = (addr - nsun5_adv_base) >> 2;
            if (addr < nsun5_adv_base || slot >= nsun5_adv_slots || nsun5_adv_table[slot] == nullptr)
            {
                std::fprintf(stderr, "[fn] %x is not an ADV function\n", addr);
                continue;
            }
            g_countOriginal[g_countUsed] = nsun5_adv_table[slot];
            g_countAddress[g_countUsed] = addr;
            nsun5_adv_table[slot] = kCalls[g_countUsed];
            ++g_countUsed;
        }
        std::fprintf(stderr, "[fn] counting %d ADV functions\n", g_countUsed);
    }
    void logCounts(uint64_t tick)
    {
        if (g_countUsed == 0)
            return;
        static uint64_t s_win[4] = {};
        static const bool s_windows = [] {
            const char *w = std::getenv("HL_FNCOUNT_WIN");
            unsigned long long v[4];
            if (w == nullptr || std::sscanf(w, "%llu:%llu,%llu:%llu", &v[0], &v[1], &v[2], &v[3]) != 4)
                return false;
            for (int i = 0; i < 4; ++i)
                s_win[i] = v[i];
            return true;
        }();
        if (s_windows)
        {
            static uint32_t s_a[kCountMax];
            if (tick == s_win[0] || tick == s_win[2])
                std::fill(g_countCalls, g_countCalls + g_countUsed, 0u);
            else if (tick == s_win[1])
                std::copy(g_countCalls, g_countCalls + g_countUsed, s_a);
            else if (tick == s_win[3])
            {
                for (int i = 0; i < g_countUsed; ++i)
                    if ((s_a[i] == 0u) != (g_countCalls[i] == 0u))
                        std::fprintf(stderr, "[fn] only %s %x: %u calls\n", s_a[i] != 0u ? "A" : "B", g_countAddress[i], s_a[i] + g_countCalls[i]);
                std::fprintf(stderr, "[fn] windows done\n");
            }
            return;
        }
        if (tick % 50u != 0u)
            return;
        std::string line;
        for (int i = 0; i < g_countUsed; ++i)
            if (g_countCalls[i] != 0u)
            {
                char item[32];
                std::snprintf(item, sizeof(item), " %x:%u", g_countAddress[i], g_countCalls[i]);
                line += item;
                g_countCalls[i] = 0u;
            }
        std::fprintf(stderr, "[fn] v%llu%s\n", static_cast<unsigned long long>(tick), line.c_str());
    }

    constexpr uint32_t kAdvFree = 0x723970u;
    PS2Runtime::RecompiledFunction g_advFreeOriginal = nullptr;
    uint64_t g_advFreeTick = 0;
    std::atomic<uint32_t> g_area{0u}, g_advFreeArea{~0u};
