    bool menuOnline()
    {
        return g_menuOnlineEnv.load(std::memory_order_relaxed) || hl_game::g_menuOnline.load(std::memory_order_relaxed);
    }
    int textLanguage()
    {
        if (std::memcmp(g_rdram + kTextOverlay, "MWo3", 4) != 0)
            return 0;
        const uint32_t id = read32(kTextOverlay + 4u);
        return id >= 4u && id <= 8u ? static_cast<int>(id - 4u) : 0;
    }
    // Indonesian strings of the program (hl_indo_elf.h); menu and story text come from TEXTIND.BIN on the disc reads.
    // Only a place that still holds exactly the other language's bytes is written.
    void applyTextId(uint8_t *rdram, bool on)
    {
        for (const HlIndoElf &e : kHlIndoElf)
        {
            uint8_t *p = rdram + (e.at & 0x1FFFFFFu);
            if (std::memcmp(p, on ? e.en : e.id, e.len) == 0)
                std::memcpy(p, on ? e.id : e.en, e.len);
        }
    }

    const char *const kOnlineDescription[5] = {
        "<color00FFFF>Naruto Online<WHITE>: fight other players over the internet.",
        "<color00FFFF>Naruto Online<WHITE> : combattez d'autres joueurs sur Internet.",
        "<color00FFFF>Naruto Online<WHITE>: kaempfe gegen andere Spieler im Internet.",
        "<color00FFFF>Naruto Online<WHITE>: sfida altri giocatori su Internet.",
        "<color00FFFF>Naruto Online<WHITE>: lucha contra otros jugadores por Internet.",
    };
    const char *const kOnlineMessage[5] = {
        "<color080860>Naruto Online<BLACK><br>Quick Match, Create Room or Join Room.",
        "<color080860>Naruto Online<BLACK><br>Partie rapide, creer ou rejoindre une salle.",
        "<color080860>Naruto Online<BLACK><br>Schnelles Spiel, Raum erstellen oder beitreten.",
        "<color080860>Naruto Online<BLACK><br>Partita rapida, crea o entra in una stanza.",
        "<color080860>Naruto Online<BLACK><br>Partida rapida, crear o unirse a una sala.",
    };
    const char *onlineDescription()
    {
        return hl_game::g_appIndo.load(std::memory_order_relaxed)
                   ? "<color00FFFF>Naruto Online<WHITE>: lawan pemain lain lewat internet."
                   : kOnlineDescription[0];
    }
    const char *onlineMessage()
    {
        return hl_game::g_appIndo.load(std::memory_order_relaxed)
                   ? "<color080860>Naruto Online<BLACK><br>Quick Match, Buat Room, atau Gabung Room."
                   : kOnlineMessage[0];
    }
    uint32_t onlineString(int slot, const char *text)
    {
        const uint32_t at = kOnlineStrings + static_cast<uint32_t>(slot) * kOnlineStringMax;
        if (g_onlineStringsOk < 0)
        {
            const uint8_t *p = g_rdram + kOnlineStrings;
            g_onlineStringsOk = std::all_of(p, p + 2u * kOnlineStringMax, [](uint8_t b) { return b == 0u; }) ? 1 : 0;
            std::fprintf(stderr, "[online] strings at %x: %s\n", kOnlineStrings, g_onlineStringsOk ? "free" : "in use, menu text left alone");
        }
        if (g_onlineStringsOk == 0)
            return 0u;
        const size_t n = std::min(std::strlen(text), static_cast<size_t>(kOnlineStringMax - 1u));
        std::memcpy(g_rdram + at, text, n);
        std::memset(g_rdram + at + n, 0, kOnlineStringMax - n);
        return at;
    }
    uint32_t msEntry(uint32_t menu, uint32_t i) { return read32(menu + kMsIds + i * 4u); }

    struct LabelPiece
    {
        uint16_t band, a, b, r0, r1;
    };
    constexpr uint32_t kLabelOptions = 176u, kLabelCollection = 224u, kLabelEmpty = 320u, kLabelFree = 416u, kLabelRows = 48u;
    constexpr uint32_t kLabelWidth = 256u, kLabelBytes = 256u * 512u;
    constexpr LabelPiece kOnlineLabel[][2] = {
        {{kLabelOptions, 50, 88, 0, 48}, {}},
        {{kLabelCollection, 200, 232, 0, 48}, {}},
        {{kLabelCollection, 86, 100, 0, 48}, {}},
        {{kLabelCollection, 86, 100, 0, 27}, {kLabelCollection, 170, 184, 33, 46}},
        {{kLabelCollection, 200, 232, 0, 48}, {}},
        {{kLabelFree, 217, 248, 0, 48}, {}},
    };
    uint32_t labelTexture()
    {
        static const char kName[] = "TEX_modesel02";
        const uint8_t *ram = g_rdram;
        for (const uint8_t *p = ram + 0x100000u; (p = static_cast<const uint8_t *>(memmem(p, (ram + (32u << 20)) - p, kName, sizeof(kName)))) != nullptr; ++p)
        {
            const uint32_t entry = static_cast<uint32_t>(p - ram);
            if ((entry & 7u) != 0u)
                continue;
            const uint32_t object = read32(entry + 0x2Cu);
            if (object < 0x100000u || object >= (32u << 20) || read32(object) != entry)
                continue;
            const uint32_t upload = read32(object + 0x28u);
            if (upload < 0x100000u || upload >= (32u << 20))
                continue;
            const uint32_t pixels = read32(upload + 4u);
            if (read32(upload + 8u) == kLabelBytes / 16u && pixels >= 0x100000u && pixels + kLabelBytes <= (32u << 20))
                return pixels;
        }
        return 0u;
    }
    void writeOnlineLabel()
    {
        const uint32_t pixels = labelTexture();
        if (pixels == 0u)
        {
            std::fprintf(stderr, "[online] the boards' names (TEX_modesel02) not found: the board stays empty\n");
            return;
        }
        uint8_t *tex = g_rdram + pixels;
        uint8_t *empty = tex + kLabelEmpty * kLabelWidth;
        if (!std::all_of(empty, empty + kLabelRows * kLabelWidth, [](uint8_t b) { return b == 0u; }))
            return;

        auto isShadow = [](uint8_t v) { return v >= 28u && v <= 33u; };

        struct Glyph
        {
            uint8_t px[kLabelRows][kLabelWidth] = {};
            int minU = kLabelWidth;
            int maxU = -1;
            int width() const { return maxU >= minU ? (maxU - minU + 1) : 0; }
        };

        std::array<Glyph, 6> glyphs = {};
        for (size_t li = 0; li < 6; ++li)
        {
            Glyph &g = glyphs[li];
            const auto &letter = kOnlineLabel[li];
            for (size_t pi = 0; pi < 2; ++pi)
            {
                const LabelPiece &piece = letter[pi];
                if (piece.r1 <= piece.r0 || piece.b <= piece.a)
                    continue;
                int pMinU = kLabelWidth, pMaxU = -1;
                for (uint32_t row = piece.r0; row < piece.r1 && row < kLabelRows; ++row)
                {
                    const int shift = static_cast<int>(0.15f * static_cast<float>(row) + 0.5f);
                    const uint8_t *rowSrc = tex + (piece.band + row) * kLabelWidth;
                    for (int c = piece.a; c < piece.b; ++c)
                    {
                        const int sx = c + shift;
                        if (sx < 0 || sx >= static_cast<int>(kLabelWidth))
                            continue;
                        const uint8_t v = rowSrc[sx];
                        if (v == 0u)
                            continue;
                        const int u = c - piece.a;
                        if (u < 0 || u >= static_cast<int>(kLabelWidth))
                            continue;
                        if (pi == 0)
                        {
                            g.px[row][u] = v;
                            if (u < g.minU) g.minU = u;
                            if (u > g.maxU) g.maxU = u;
                        }
                        else
                        {
                            if (u < pMinU) pMinU = u;
                            if (u > pMaxU) pMaxU = u;
                        }
                    }
                }
                if (pi == 1 && pMaxU >= pMinU && g.maxU >= g.minU)
                {
                    const int stemCenter = (g.minU + g.maxU) / 2;
                    const int dotCenter = (pMinU + pMaxU) / 2;
                    const int offset = stemCenter - dotCenter;
                    for (uint32_t row = piece.r0; row < piece.r1 && row < kLabelRows; ++row)
                    {
                        const int shift = static_cast<int>(0.15f * static_cast<float>(row) + 0.5f);
                        const uint8_t *rowSrc = tex + (piece.band + row) * kLabelWidth;
                        for (int c = piece.a; c < piece.b; ++c)
                        {
                            const int sx = c + shift;
                            if (sx < 0 || sx >= static_cast<int>(kLabelWidth))
                                continue;
                            const uint8_t v = rowSrc[sx];
                            if (v == 0u)
                                continue;
                            const int u = (c - piece.a) + offset;
                            if (u >= 0 && u < static_cast<int>(kLabelWidth))
                            {
                                if (g.px[row][u] == 0u || (isShadow(g.px[row][u]) && !isShadow(v)))
                                    g.px[row][u] = v;
                            }
                        }
                    }
                }
            }
        }

        static constexpr int kGap[6] = {-2, -2, -2, -2, -2, 0};
        int totalW = 0;
        for (size_t li = 0; li < 6; ++li)
            totalW += glyphs[li].width() + kGap[li];

        int cursor = (static_cast<int>(kLabelWidth) - totalW) / 2;
        for (size_t li = 0; li < 6; ++li)
        {
            const Glyph &g = glyphs[li];
            const int gw = g.width();
            if (gw <= 0)
                continue;
            for (uint32_t row = 0; row < kLabelRows; ++row)
            {
                const int shift = static_cast<int>(0.15f * static_cast<float>(row) + 0.5f);
                uint8_t *dst = empty + row * kLabelWidth;
                for (int u = g.minU; u <= g.maxU; ++u)
                {
                    const uint8_t v = g.px[row][u];
                    if (v == 0u)
                        continue;
                    const int tx = cursor + (u - g.minU) + shift;
                    if (tx < 0 || tx >= static_cast<int>(kLabelWidth))
                        continue;
                    if (dst[tx] == 0u || (isShadow(dst[tx]) && !isShadow(v)))
                        dst[tx] = v;
                }
            }
            cursor += gw + kGap[li];
        }
        std::fprintf(stderr, "[online] board name (native raw glyphs + tight kerning) written into %x (totalW=%d)\n",
                     pixels, totalW);
    }

