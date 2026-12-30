
    PS2Runtime::RecompiledFunction g_camSetOriginal = nullptr;
    void cameraSetScale(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        static int s_n = 0;
        if (s_n < 60)
        {
            ++s_n;
            std::fprintf(stderr, "[camset] v%llu camera 0x%x scale %g ra 0x%x, init called from 0x%x\n", static_cast<unsigned long long>(g_tick),
                         GPR_U32(ctx, 4), ctx->f[12], GPR_U32(ctx, 31), read32(GPR_U32(ctx, 29) + 0x40u));
        }
        g_camSetOriginal(rdram, ctx, runtime);
    }

    PS2Runtime::RecompiledFunction g_mallocOriginal = nullptr;
    void gameMalloc(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        const uint32_t size = GPR_U32(ctx, 4), ra = GPR_U32(ctx, 31);
        const bool pool = ra == 0x118D3Cu || ra == 0x118D58u;
        if (pool)
            SET_GPR_U32(ctx, 4, size + 0x10u);
        g_mallocOriginal(rdram, ctx, runtime);
        if (pool && GPR_U32(ctx, 2) != 0u)
            SET_GPR_U32(ctx, 2, GPR_U32(ctx, 2) + 0x10u);
        static const bool s_log = std::getenv("HL_CAM_LOG") != nullptr;
        static int s_n = 0;
        if (s_log && (s_n++ < 4 || GPR_U32(ctx, 2) != 0u))
            std::fprintf(stderr, "[malloc] v%llu size 0x%x ra 0x%x -> 0x%x\n", static_cast<unsigned long long>(g_tick), size, ra, GPR_U32(ctx, 2));
    }

    constexpr uint32_t kSifSendCmdCall = 0x161E10u, kSifSendCmdOriginal = 0x161CB0u;
    uint32_t g_codeHeader = 0u;
    void modCodeTable()
    {
        if (g_codeHeader == 0u)
        {
            g_codeHeader = 1u;
            const uint32_t jal = read32(kSifSendCmdCall);
            const uint32_t target = (jal & 0x03FFFFFFu) << 2;
            if ((jal >> 26) == 3u && target != kSifSendCmdOriginal && (read32(target) & 0xFFFF0000u) == 0x3C0C0000u &&
                (read32(target + 4u) & 0xFFFF0000u) == 0x358C0000u)
            {
                g_codeHeader = (read32(target) << 16) | (read32(target + 4u) & 0xFFFFu);
                std::fprintf(stderr, "[codes] the mod's code table at 0x%x (engine 0x%x)\n", g_codeHeader, target);
            }
        }
        if (g_codeHeader == 1u)
            return;
        const uint32_t header = read32(g_codeHeader);
        uint32_t entry = (header >> 7) & 0x1FFFFFFu;
        for (uint32_t n = (header & 0x7Fu) + 1u; n != 0u; --n, entry += 8u)
        {
            const uint32_t where = read32(entry), value = read32(entry + 4u);
            uint32_t store = read32(g_codeHeader - (where & 0x7Fu));
            if ((store & 0xFFFF0000u) == 0x10000000u)
                store = read32(g_codeHeader - (where & 0x7Fu) + 4u);
            uint8_t *p = g_rdram + ((where >> 7) & 0x1FFFFFFu);
            switch (store >> 26)
            {
            case 0x28: *p = static_cast<uint8_t>(value); break;
            case 0x29: { const uint16_t v = static_cast<uint16_t>(value); std::memcpy(p, &v, 2); break; }
            case 0x2B: std::memcpy(p, &value, 4); break;
            default: break;
            }
        }
    }
#include "game/iop_native/iop_audio.inc"
    PS2Runtime::RecompiledFunction g_callRpcOriginal = nullptr, g_bindRpcOriginal = nullptr;
    void sifCallRpc(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        modCodeTable();
        if (hl_iop_audio::onCallRpc(rdram, ctx, g_tick))
            return;
        g_callRpcOriginal(rdram, ctx, runtime);
    }
    void sifBindRpc(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        modCodeTable();
        hl_iop_audio::noteBind(GPR_U32(ctx, 4), GPR_U32(ctx, 5));
        g_bindRpcOriginal(rdram, ctx, runtime);
    }

    void cameraMatrices(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
    {
        cameraScale(rdram, GPR_U32(ctx, 4));
        g_cameraOriginal(rdram, ctx, runtime);
    }

