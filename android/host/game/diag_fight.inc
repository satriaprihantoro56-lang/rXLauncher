    // Sekali jalan: isi struct fighter P1 ke log, lalu hanya word yang berubah.
    void diagFight(uint32_t f, const uint8_t *mem, uint64_t tick)
    {
        static const char *s_done = std::getenv("HL_DIAG_DONE");
        static constexpr uint32_t kWords = 0x180u; // 0x600 byte
        static const uint64_t kAt[] = {0u, 2u, 4u, 50u, 1000u, 1002u};
        static uint32_t s_step = 0u, s_addr = 0u, s_prev[kWords];
        static uint64_t s_start = 0u;
        if (s_done == nullptr || s_step >= 6u)
            return;
        if (f != s_addr) { s_addr = f; s_step = 0u; }
        if (s_step != 0u && tick - s_start < kAt[s_step])
            return;
        if (s_step == 0u)
            s_start = tick;
        uint32_t now[kWords];
        std::memcpy(now, mem, sizeof(now));
        std::fprintf(stderr, "[diag] fighter 0x%x sampel %u +%llu", f, s_step, static_cast<unsigned long long>(tick - s_start));
        for (uint32_t i = 0u; i < kWords; ++i)
            if (s_step == 0u ? now[i] != 0u : now[i] != s_prev[i])
                std::fprintf(stderr, " %x:%x", i * 4u, now[i]);
        std::fprintf(stderr, "\n");
        std::memcpy(s_prev, now, sizeof(now));
        if (++s_step == 6u)
        {
            if (FILE *d = std::fopen(s_done, "w"))
                std::fclose(d);
            std::fprintf(stderr, "[diag] SELESAI, kirim nsun5.log\n");
        }
    }
