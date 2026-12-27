#if defined(HL_WATCH_BUILD)
    constexpr uint32_t kHeapFree = 0x1181B0u;
    PS2Runtime::RecompiledFunction g_freeOriginal = nullptr;
    int g_freeCheck = 0;

    void heapFree(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t p = GPR_U32(ctx, 4);
        if (p != 0u)
        {
            const uint32_t h = p - 0x10u;
            auto ok = [](uint32_t a) { return (a & 15u) == 0u && a >= 0x100000u && a < 0x2000000u; };
            const uint32_t before = read32(h), after = read32(h + 4u);
            const bool linked = ok(h) && ok(before) && ok(after) && read32(before + 4u) == h && read32(after) == h;
            if (!linked)
            {
                static int s_count = 0;
                if (s_count++ < 60)
                {
                    const uint32_t sp = GPR_U32(ctx, 29);
                    char calls[256];
                    int n = 0, found = 0;
                    calls[0] = 0;
                    for (uint32_t o = 0; o < 0x200u && found < 10 && n < 200; o += 4u)
                    {
                        const uint32_t w = read32(sp + o);
                        if (w >= 0x100008u && w < 0x3d5760u && (w & 3u) == 0u)
                        {
                            n += std::snprintf(calls + n, sizeof(calls) - n, " sp+%x:%x", o, w);
                            ++found;
                        }
                    }
                    std::fprintf(stderr, "[free] v%llu bad free 0x%08x: header %08x %08x %08x %08x, ra 0x%x, sp 0x%x, thread %d%s; stack%s\n",
                                 static_cast<unsigned long long>(g_tick), p, before, after, read32(h + 8u), read32(h + 12u),
                                 GPR_U32(ctx, 31), sp, runtime->eeScheduler().currentThreadId(), g_freeCheck >= 2 ? " (skipped)" : "", calls);
                }
                if (g_freeCheck >= 2)
                {
                    ctx->pc = GPR_U32(ctx, 31);
                    return;
                }
            }
        }
        g_freeOriginal(rdram, ctx, runtime);
    }

    void stackCalls(uint32_t sp, char *out, size_t size);
    constexpr uint32_t kListFree = 0x18DB30u;
    PS2Runtime::RecompiledFunction g_listFreeOriginal = nullptr;

    void listFree(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t obj = GPR_U32(ctx, 4);
        auto ok = [](uint32_t a) { return a == 0u || ((a & 15u) == 0u && a >= 0x100000u && a < 0x2000000u); };
        static int s_logged = 0;
        if (obj != 0u && ok(obj) && s_logged < 20)
        {
            uint32_t nodes[64];
            int n = 0;
            uint32_t q = read32(obj + 0x14u);
            while (q != 0u && ok(q) && n < 64)
            {
                nodes[n++] = q;
                q = read32(q + 0x9Cu);
            }
            if (q != 0u && n < 64)
            {
                ++s_logged;
                char list[64 * 10 + 1];
                int m = 0;
                list[0] = 0;
                for (int i = 0; i < n && m < static_cast<int>(sizeof(list)) - 10; ++i)
                    m += std::snprintf(list + m, sizeof(list) - m, " %x", nodes[i]);
                char calls[200];
                stackCalls(GPR_U32(ctx, 29), calls, sizeof(calls));
                std::fprintf(stderr, "[listfree] v%llu obj 0x%08x (header %08x %08x %08x %08x): %d nodes%s, then 0x%08x; stack%s\n",
                             static_cast<unsigned long long>(g_tick), obj, read32(obj - 0x10u), read32(obj - 0xCu), read32(obj - 8u),
                             read32(obj - 4u), n, list, q, calls);
                const uint32_t last = n > 0 ? nodes[n - 1] : obj;
                for (uint32_t a = last - 0x10u; a < last + 0xC0u; a += 16u)
                    std::fprintf(stderr, "[listfree]   %08x: %08x %08x %08x %08x\n", a, read32(a), read32(a + 4u), read32(a + 8u), read32(a + 12u));
            }
        }
        g_listFreeOriginal(rdram, ctx, runtime);
    }

    constexpr uint32_t kListAppend = 0x18D410u;
    PS2Runtime::RecompiledFunction g_appendOriginal = nullptr;

    void stackCalls(uint32_t sp, char *out, size_t size)
    {
        int n = 0, found = 0;
        out[0] = 0;
        for (uint32_t o = 0; o < 0x200u && found < 8 && n < static_cast<int>(size) - 24; o += 4u)
        {
            const uint32_t w = read32(sp + o);
            if (w >= 0x100008u && w < 0x3d5760u && (w & 3u) == 0u)
            {
                n += std::snprintf(out + n, size - n, " %x", w);
                ++found;
            }
        }
    }

    void listAppend(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t list = GPR_U32(ctx, 5);
        const uint32_t tail = read32(list + 8u);
        const uint32_t at = read32(tail);
        static int s_logged = 0, s_seen = 0;
        ++s_seen;
        if ((at != 0u || s_seen <= 3) && s_logged < 60)
        {
            ++s_logged;
            char calls[200];
            stackCalls(GPR_U32(ctx, 29), calls, sizeof(calls));
            std::fprintf(stderr, "[list] v%llu append #%d: owner 0x%08x list 0x%08x tail 0x%08x holds 0x%08x%s, ra 0x%x, thread %d; stack%s\n",
                         static_cast<unsigned long long>(g_tick), s_seen, GPR_U32(ctx, 4), list, tail, at, at != 0u ? " (STALE TAIL)" : "",
                         GPR_U32(ctx, 31), runtime->eeScheduler().currentThreadId(), calls);
        }
        g_appendOriginal(rdram, ctx, runtime);
    }
#endif
