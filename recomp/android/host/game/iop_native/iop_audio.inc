// v1.76/v1.77 IOP Audio & Streaming Native dispatcher:
//   I6 sdrdrv   (0x80000701) -> hl_snd_native::onSdrRpc
//   I4 SNDBASE  (0x00012346) -> hl_snd_native::onSndBaseRpc
//   I5 CRI_ADXI (0x90000200) -> hl_cri_adxi::onRpc (+ pure C++ ADX ADPCM decoder)
// Included from game/engine_hooks.inc (no build.yml edit needed).
#include "game/iop_native/snd_base.inc"
#include "game/iop_native/cri_adxi.inc"

namespace hl_iop_audio
{
    constexpr uint32_t kSidSndBase = 0x00012346u;
    constexpr uint32_t kSidSdrDrv  = 0x80000701u;
    constexpr uint32_t kSidCriAdxi = 0x90000200u;
    constexpr uint32_t kSidFileIo   = 0x80000001u;
    constexpr uint32_t kSidHeap     = 0x80000003u;
    constexpr uint32_t kSidLoadFile = 0x80000006u;
    constexpr uint32_t kSidCdvdMin  = 0x80000592u;
    constexpr uint32_t kSidCdvdMax  = 0x8000059cu;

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
    uint64_t g_ioCalls = 0u;
    uint64_t g_cdvdCalls = 0u;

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

    inline bool onCallRpc(uint8_t *rdram, R5900Context *ctx, uint64_t /*tick*/)
    {
        const uint32_t cd = GPR_U32(ctx, 4);
        const uint32_t fno = GPR_U32(ctx, 5);
        // SifCallRpc(cd, fno, mode, send, ssize, recv, rsize, end_func, end_para)
        const uint32_t sendBuf = GPR_U32(ctx, 7);
        const uint32_t recvBuf = GPR_U32(ctx, 9);
        const uint32_t rsize   = GPR_U32(ctx, 10);
        const uint32_t sid = sidForClient(cd);
        if (sid == 0u)
            return false;

        if (sid == kSidSdrDrv || sid == kSidSndBase || sid == kSidCriAdxi)
        {
            static uint64_t s_seen[96];
            static uint32_t s_count = 0u;
            const uint64_t key = (static_cast<uint64_t>(sid) << 32) | fno;
            uint32_t i = 0u;
            while (i < s_count && s_seen[i] != key)
                ++i;
            if (i == s_count && s_count < 96u)
            {
                s_seen[s_count++] = key;
                const uint32_t ssize = GPR_U32(ctx, 8);
                std::fprintf(stderr, "[rpc] sid=%08x fno=%x ssize=%u rsize=%u send", sid, fno, ssize, rsize);
                const uint32_t at = sendBuf & 0x1FFFFFFu;
                for (uint32_t w = 0u; w < 16u && w * 4u < ssize && at + w * 4u + 4u <= 0x2000000u; ++w)
                {
                    uint32_t v;
                    std::memcpy(&v, rdram + at + w * 4u, 4);
                    std::fprintf(stderr, " %08x", v);
                }
                std::fprintf(stderr, "\n");
            }
        }

        if (sid == kSidSdrDrv)
        {
            ++g_sdrCalls;
            hl_snd_native::onSdrRpc(rdram, fno, sendBuf);
        }
        else if (sid == kSidSndBase)
        {
            ++g_sndCalls;
            hl_snd_native::onSndBaseRpc(rdram, fno, sendBuf);
        }
        else if (sid == kSidCriAdxi)
        {
            ++g_adxiCalls;
            hl_cri_adxi::onRpc(rdram, fno, sendBuf);
        }
        else if (sid == kSidFileIo || sid == kSidHeap || sid == kSidLoadFile)
        {
            ++g_ioCalls;
            return false;
        }
        else if (sid >= kSidCdvdMin && sid <= kSidCdvdMax)
        {
            ++g_cdvdCalls;
            return false;
        }
        else
        {
            return false;
        }

        const uint64_t total = g_sdrCalls + g_sndCalls + g_adxiCalls;
        if (total == 1u || total % 250u == 0u)
        {
            std::fprintf(stderr, "[iop-native] sdr=%llu snd=%llu adxi=%llu io=%llu cdvd=%llu bypassed=%llu sr=%u bank=%d (last sid=0x%08x fno=0x%x)\n",
                         static_cast<unsigned long long>(g_sdrCalls),
                         static_cast<unsigned long long>(g_sndCalls),
                         static_cast<unsigned long long>(g_adxiCalls),
                         static_cast<unsigned long long>(g_ioCalls),
                         static_cast<unsigned long long>(g_cdvdCalls),
                         static_cast<unsigned long long>(g_nativeHandled),
                         hl_cri_adxi::g_state.sampleRate,
                         hl_snd_native::g_snd.bankRequested ? 1 : 0,
                         sid, fno);
        }

        // Safe hybrid mode: keep forwarding to runtime IOP until native SPU2/DMA response buffers
        // are proven crash-free & full-volume on device (prevents intro FMV hang / silent audio).
        // HL_IOP_AUDIO_FULL=1 enables opt-in bypass for testing.
        static const bool s_fullBypass = (std::getenv("HL_IOP_AUDIO_FULL") != nullptr && std::atoi(std::getenv("HL_IOP_AUDIO_FULL")) != 0);
        if (s_fullBypass && sid == kSidSdrDrv)
        {
            hl_snd_native::handleSdrNative(rdram, fno, sendBuf, recvBuf, rsize);
            ++g_nativeHandled;
            SET_GPR_U32(ctx, 2, 0u);
            return true;
        }
        if (s_fullBypass && sid == kSidSndBase)
        {
            hl_snd_native::handleSndBaseNative(rdram, fno, sendBuf, recvBuf, rsize);
            ++g_nativeHandled;
            SET_GPR_U32(ctx, 2, 0u);
            return true;
        }
        if (s_fullBypass && sid == kSidCriAdxi)
        {
            hl_snd_native::fillRecvZero(rdram, recvBuf, rsize);
            ++g_nativeHandled;
            SET_GPR_U32(ctx, 2, 0u);
            return true;
        }
        return false;
    }
}
