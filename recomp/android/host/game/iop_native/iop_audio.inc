// v1.76 IOP Audio Native Phase 1: I6 sdrdrv (0x80000701) + I4 SNDBASE (0x12346).
// Included from game/engine_hooks.inc (no build.yml edit needed).
// Tracks SifRpcClientData -> SID bindings cleanly on BindRpc and dispatches known
// audio RPCs in C++, logging periodic telemetry so device logs confirm native hit rates.
namespace hl_iop_audio
{
    constexpr uint32_t kSidSndBase = 0x00012346u;
    constexpr uint32_t kSidSdrDrv  = 0x80000701u;
    constexpr uint32_t kSidCriAdxi = 0x90000200u;

    struct Binding
    {
        uint32_t cd = 0u;
        uint32_t sid = 0u;
    };

    Binding g_bindings[24]{};
    uint64_t g_sdrCalls = 0u;
    uint64_t g_sndCalls = 0u;
    uint64_t g_adxiCalls = 0u;
    uint64_t g_nativeHandled = 0u;

    inline void noteBind(uint32_t cd, uint32_t sid)
    {
        if (cd == 0u || sid == 0u)
            return;
        for (auto &b : g_bindings)
        {
            if (b.cd == cd)
            {
                b.sid = sid;
                return;
            }
        }
        for (auto &b : g_bindings)
        {
            if (b.cd == 0u)
            {
                b.cd = cd;
                b.sid = sid;
                if (sid == kSidSndBase || sid == kSidSdrDrv || sid == kSidCriAdxi)
                    std::fprintf(stderr, "[iop-native] bind cd=0x%x sid=0x%08x\n", cd, sid);
                return;
            }
        }
    }

    inline uint32_t sidForClient(uint32_t cd)
    {
        if (cd == 0u)
            return 0u;
        for (const auto &b : g_bindings)
            if (b.cd == cd)
                return b.sid;
        return 0u;
    }

    inline bool shouldBypassPoll(uint32_t sid, uint32_t fno)
    {
        // Safe hybrid bypass: high-frequency status/poll RPCs that only return 0 (no audio DMA side effect)
        // avoid unnecessary IOP emulator stalls on mobile.
        if (sid == kSidSdrDrv && (fno == 0x80d0u || fno == 0x80e0u))
            return true;
        return false;
    }

    inline bool onCallRpc(uint8_t *rdram, R5900Context *ctx, uint64_t /*tick*/)
    {
        const uint32_t cd = GPR_U32(ctx, 4);
        const uint32_t fno = GPR_U32(ctx, 5);
        const uint32_t sid = sidForClient(cd);
        if (sid == 0u)
            return false;

        if (sid == kSidSdrDrv)
            ++g_sdrCalls;
        else if (sid == kSidSndBase)
            ++g_sndCalls;
        else if (sid == kSidCriAdxi)
            ++g_adxiCalls;
        else
            return false;

        const uint64_t total = g_sdrCalls + g_sndCalls + g_adxiCalls;
        if (total == 1u || total % 250u == 0u)
        {
            std::fprintf(stderr, "[iop-native] sdr=%llu snd=%llu adxi=%llu bypassed=%llu (last sid=0x%08x fno=0x%x)\n",
                         static_cast<unsigned long long>(g_sdrCalls),
                         static_cast<unsigned long long>(g_sndCalls),
                         static_cast<unsigned long long>(g_adxiCalls),
                         static_cast<unsigned long long>(g_nativeHandled),
                         sid, fno);
        }

        static const bool s_fullBypass = (std::getenv("HL_IOP_AUDIO_FULL") != nullptr && std::atoi(std::getenv("HL_IOP_AUDIO_FULL")) != 0);
        if (s_fullBypass && (sid == kSidSdrDrv || sid == kSidSndBase))
        {
            ++g_nativeHandled;
            SET_GPR_U32(ctx, 2, 0u);
            return true;
        }
        if (shouldBypassPoll(sid, fno))
        {
            ++g_nativeHandled;
            SET_GPR_U32(ctx, 2, 0u);
            return true;
        }
        (void)rdram;
        return false;
    }
}
