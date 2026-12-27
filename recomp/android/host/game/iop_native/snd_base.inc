// v1.76 IOP Audio Native (I4 SNDBASE 0x12346 + I6 sdrdrv 0x80000701) command state.
// Included from game/iop_native/iop_audio.inc.
// Maps all confirmed active fno values from TECNO LI7 device logs (docs/IOP_NATIVE.md).
namespace hl_snd_native
{
    struct SdrState
    {
        uint32_t initCalls = 0u;
        uint32_t paramCalls = 0u;
        uint32_t voiceXferCalls = 0u;
        uint32_t statusPolls = 0u;
        uint32_t lastFno = 0u;
        int32_t masterVol = 0x3FFF;
    };

    struct SndBaseState
    {
        char dataDir[64]{};
        char bankFile[64]{};
        bool bankRequested = false;
        uint32_t cmdCounts[8]{};
        uint32_t lastFno = 0u;
    };

    SdrState g_sdr{};
    SndBaseState g_snd{};

    inline void copyGuestStr(uint8_t *rdram, uint32_t addr, char *dst, std::size_t cap)
    {
        if (rdram == nullptr || addr == 0u || cap == 0u)
            return;
        const uint32_t off = addr & 0x1FFFFFFu;
        if (off >= 0x2000000u)
            return;
        std::size_t n = 0;
        while (n + 1 < cap && (off + n) < 0x2000000u)
        {
            const char c = static_cast<char>(rdram[off + n]);
            dst[n] = c;
            if (c == '\0')
                return;
            ++n;
        }
        dst[n] = '\0';
    }

    inline void onSdrRpc(uint8_t *rdram, uint32_t fno, uint32_t sendBuf)
    {
        g_sdr.lastFno = fno;
        switch (fno)
        {
        case 0x8000u: ++g_sdr.initCalls; break;
        case 0x8010u:
            ++g_sdr.paramCalls;
            if (rdram != nullptr && sendBuf != 0u && (sendBuf & 0x1FFFFFFu) + 8u <= 0x2000000u)
            {
                int32_t val = 0;
                std::memcpy(&val, rdram + ((sendBuf + 4u) & 0x1FFFFFFu), sizeof(val));
                if (val >= 0 && val <= 0x7FFF)
                    g_sdr.masterVol = val;
            }
            break;
        case 0x8050u:
        case 0x8070u:
        case 0x8130u:
        case 0x8131u:
            ++g_sdr.paramCalls;
            break;
        case 0x80d0u:
        case 0x80e0u:
            ++g_sdr.statusPolls;
            break;
        case 0x8100u:
            ++g_sdr.voiceXferCalls;
            break;
        default:
            break;
        }
    }

    inline void onSndBaseRpc(uint8_t *rdram, uint32_t fno, uint32_t sendBuf)
    {
        g_snd.lastFno = fno;
        if (fno >= 0x00a0u && fno <= 0x00a3u) { ++g_snd.cmdCounts[0]; return; }
        switch (fno)
        {
        case 0x00b0u:
        case 0x00b2u: ++g_snd.cmdCounts[1]; break;
        case 0x0100u:
        case 0x0140u: ++g_snd.cmdCounts[2]; break;
        case 0x0310u:
        case 0x0320u: ++g_snd.cmdCounts[3]; break;
        case 0x1340u:
            ++g_snd.cmdCounts[4];
            copyGuestStr(rdram, sendBuf, g_snd.dataDir, sizeof(g_snd.dataDir));
            std::fprintf(stderr, "[iop-native] SNDBASE dir='%s'\n", g_snd.dataDir);
            break;
        case 0x1350u:
            ++g_snd.cmdCounts[5];
            copyGuestStr(rdram, sendBuf, g_snd.bankFile, sizeof(g_snd.bankFile));
            g_snd.bankRequested = true;
            std::fprintf(stderr, "[iop-native] SNDBASE bank='%s'\n", g_snd.bankFile);
            break;
        case 0x8010u:
        case 0x8100u:
        case 0x9050u:
        case 0x9051u:
        case 0x9052u:
        case 0x9053u:
        case 0x9210u:
        case 0x9400u:
            ++g_snd.cmdCounts[6];
            break;
        default:
            ++g_snd.cmdCounts[7];
            break;
        }
    }

    inline void fillRecvZero(uint8_t *rdram, uint32_t recvBuf, uint32_t rsize)
    {
        if (rdram == nullptr || recvBuf == 0u || rsize == 0u)
            return;
        const uint32_t off = recvBuf & 0x1FFFFFFu;
        const uint32_t safeLen = (rsize <= 1024u) ? rsize : 1024u;
        if (off + safeLen <= 0x2000000u)
            std::memset(rdram + off, 0, safeLen);
    }

    inline bool handleSdrNative(uint8_t *rdram, uint32_t fno, uint32_t sendBuf, uint32_t recvBuf, uint32_t rsize)
    {
        onSdrRpc(rdram, fno, sendBuf);
        fillRecvZero(rdram, recvBuf, rsize);
        return true;
    }

    inline bool handleSndBaseNative(uint8_t *rdram, uint32_t fno, uint32_t sendBuf, uint32_t recvBuf, uint32_t rsize)
    {
        onSndBaseRpc(rdram, fno, sendBuf);
        fillRecvZero(rdram, recvBuf, rsize);
        return true;
    }
}
