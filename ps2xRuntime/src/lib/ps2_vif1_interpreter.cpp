#include <cstdio>
// Based on Blackline Interactive implementation
#if defined(PS2X_HEADLESS_HOST)
#include "runtime/hl_vu_worker.h"
#endif
#include "runtime/ps2_memory.h"
#include "runtime/hl_vif_dump.h"
#include "runtime/hl_nominum_vu1.h"
#include <chrono>
#include <cstdlib>
#include <mutex>
extern std::mutex g_hlGifCapMutex;
extern std::FILE *g_hlVuCap;
#include <cstring>
#include <iostream>

enum VIFCmd : uint8_t
{
    VIF_NOP = 0x00,
    VIF_STCYCL = 0x01,
    VIF_OFFSET = 0x02,
    VIF_BASE = 0x03,
    VIF_ITOP = 0x04,
    VIF_STMOD = 0x05,
    VIF_MSKPATH3 = 0x06,
    VIF_MARK = 0x07,
    VIF_FLUSHE = 0x10,
    VIF_FLUSH = 0x11,
    VIF_FLUSHA = 0x13,
    VIF_MSCAL = 0x14,
    VIF_MSCALF = 0x15,
    VIF_MSCNT = 0x17,
    VIF_STMASK = 0x20,
    VIF_STROW = 0x30,
    VIF_STCOL = 0x31,
    VIF_MPG = 0x4A,
    VIF_DIRECT = 0x50,
    VIF_DIRECTHL = 0x51,
};

namespace
{
    constexpr uint8_t kGifFmtImage = 2u;

    // (dataOwed, in and out: PACKED/REGLIST qwords of a tag an earlier DIRECT began. The game sends long A+D lists in DIRECTs
    // of 33 qwords; read as tags, their data turned into IMAGEs owed that took the next DIRECTs as pixels: Hinata's
    // awakening, 2026-11-13. A tag wanting more than 64 KB is not followed, as the GIF arbiter does not hold it.)
    uint32_t pendingGifImageQwc(const uint8_t *data, uint32_t sizeBytes, uint32_t &dataOwed)
    {
        if (!data || sizeBytes < 16u)
            return 0u;

        uint32_t offset = 0u;
        if (dataOwed != 0u)
        {
            const uint32_t skip = std::min<uint32_t>(dataOwed, sizeBytes / 16u);
            dataOwed -= skip;
            offset = skip * 16u;
            if (dataOwed != 0u)
                return 0u;
        }
        while (offset + 16u <= sizeBytes)
        {
            uint64_t tagLo = 0u;
            std::memcpy(&tagLo, data + offset, sizeof(tagLo));
            offset += 16u;

            const uint32_t nloop = static_cast<uint32_t>(tagLo & 0x7FFFu);
            const uint8_t flg = static_cast<uint8_t>((tagLo >> 58) & 0x3u);
            uint32_t nreg = static_cast<uint32_t>((tagLo >> 60) & 0xFu);
            if (nreg == 0u)
                nreg = 16u;

            uint64_t payloadBytes = 0u;
            if (flg == 0u) // PACKED
            {
                payloadBytes = static_cast<uint64_t>(nloop) * nreg * 16ull;
            }
            else if (flg == 1u) // REGLIST, padded to a quadword
            {
                payloadBytes = static_cast<uint64_t>(nloop) * nreg * 8ull;
                payloadBytes = (payloadBytes + 15ull) & ~15ull;
            }
            else if (flg == kGifFmtImage || flg == 3u) // FLG=3 ("disabled" in the GS manual) behaves exactly like IMAGE: NLOOP qwords of image data.
            {
                payloadBytes = static_cast<uint64_t>(nloop) * 16ull;
                const uint64_t availableBytes = sizeBytes - offset;
                if (payloadBytes > availableBytes)
                {
                    return static_cast<uint32_t>((payloadBytes - availableBytes) / 16ull);
                }
            }
            else
            {
                return 0u;
            }

            if (payloadBytes > static_cast<uint64_t>(sizeBytes - offset))
            {
                if (payloadBytes <= (64u << 10))
                    dataOwed = static_cast<uint32_t>((payloadBytes - (sizeBytes - offset)) / 16ull);
                return 0u;
            }
            offset += static_cast<uint32_t>(payloadBytes);
        }

        return 0u;
    }
}

void PS2Memory::processVIF0Data(uint32_t srcPhys, uint32_t sizeBytes)
{
    if (sizeBytes == 0u || srcPhys >= PS2_RAM_SIZE)
        return;

    const uint64_t requestedEnd = static_cast<uint64_t>(srcPhys) + static_cast<uint64_t>(sizeBytes);
    if (requestedEnd > static_cast<uint64_t>(PS2_RAM_SIZE))
        sizeBytes = PS2_RAM_SIZE - srcPhys;

    processVIF0Data(m_rdram + srcPhys, sizeBytes);
}

void PS2Memory::processVIF0Data(const uint8_t *data, uint32_t sizeBytes)
{
    if (sizeBytes == 0u)
        return;

    uint32_t pos = 0;
    while (pos + 4 <= sizeBytes)
    {
        uint32_t cmd = 0u;
        std::memcpy(&cmd, data + pos, sizeof(cmd));
        pos += 4u;

        const uint8_t opcode = static_cast<uint8_t>((cmd >> 24) & 0x7Fu);
        const uint16_t imm = static_cast<uint16_t>(cmd & 0xFFFFu);
        const uint8_t num = static_cast<uint8_t>((cmd >> 16) & 0xFFu);
        const bool irq = (cmd & 0x80000000u) != 0u;

        vif0_regs.code = cmd;
        vif0_regs.num = num;
        if (irq)
            vif0_regs.stat |= (1u << 11);

        if (opcode == VIF_NOP)
        {
            continue;
        }
        else if (opcode == VIF_STCYCL)
        {
            vif0_regs.cycle = imm;
            continue;
        }
        else if (opcode == VIF_ITOP)
        {
            vif0_regs.itops = imm & 0x3FFu;
            continue;
        }
        else if (opcode == VIF_STMOD)
        {
            vif0_regs.mode = imm & 3u;
            continue;
        }
        else if (opcode == VIF_MARK)
        {
            vif0_regs.mark = imm;
            vif0_regs.stat |= (1u << 6);
            continue;
        }
        else if (opcode == VIF_FLUSHE || opcode == VIF_FLUSH || opcode == VIF_FLUSHA)
        {
            continue;
        }
        else if (opcode == VIF_STMASK)
        {
            if (pos + 4u > sizeBytes)
                break;
            std::memcpy(&vif0_regs.mask, data + pos, sizeof(vif0_regs.mask));
            pos += 4u;
            continue;
        }
        else if (opcode == VIF_STROW)
        {
            if (pos + 16u > sizeBytes)
                break;
            std::memcpy(vif0_regs.row, data + pos, 16u);
            pos += 16u;
            continue;
        }
        else if (opcode == VIF_STCOL)
        {
            if (pos + 16u > sizeBytes)
                break;
            std::memcpy(vif0_regs.col, data + pos, 16u);
            pos += 16u;
            continue;
        }
        else if (opcode == VIF_MPG)
        {
            const uint32_t destAddr = static_cast<uint32_t>(imm & 0x1FFu) * 8u;
            const uint32_t instructionCount = (num == 0u) ? 256u : static_cast<uint32_t>(num);
            const uint32_t mpgBytes = instructionCount * 8u;
            uint32_t copyBytes = 0u;
            if (m_vu0Code && destAddr < PS2_VU0_CODE_SIZE && mpgBytes > 0u)
            {
                copyBytes = mpgBytes;
                if (destAddr + copyBytes > PS2_VU0_CODE_SIZE)
                    copyBytes = PS2_VU0_CODE_SIZE - destAddr;
                if (pos + copyBytes <= sizeBytes)
                {
                    std::memcpy(m_vu0Code + destAddr, data + pos, copyBytes);
                    markVU0CodeModified();
                }
            }

            pos += mpgBytes;
            if (pos > sizeBytes)
                break;
            continue;
        }
        else if ((opcode & 0x60u) == 0x60u)
        {
            const uint8_t vn = static_cast<uint8_t>((opcode >> 2) & 0x3u);
            const uint8_t vl = static_cast<uint8_t>(opcode & 0x3u);
            const int components = static_cast<int>(vn) + 1;
            int bitsPerComponent = 32;
            switch (vl)
            {
            case 0:
                bitsPerComponent = 32;
                break;
            case 1:
                bitsPerComponent = 16;
                break;
            case 2:
                bitsPerComponent = 8;
                break;
            case 3:
                bitsPerComponent = (vn == 3u) ? 4 : 16;
                break;
            default:
                break;
            }
            const int bitsPerVector = (vl == 3u && vn == 3u) ? 16 : (components * bitsPerComponent);
            uint32_t bytesPerVector = static_cast<uint32_t>((bitsPerVector + 7) / 8);
            const uint32_t writeVectorCount = (num == 0u) ? 256u : static_cast<uint32_t>(num);
            uint32_t cl = vif0_regs.cycle & 0xFFu;
            uint32_t wl = (vif0_regs.cycle >> 8) & 0xFFu;
            if (cl == 0u)
                cl = 1u;
            if (wl == 0u)
                wl = 1u;
            uint32_t sourceVectorCount = writeVectorCount;
            if (cl < wl)
            {
                const uint32_t fullBlocks = writeVectorCount / wl;
                uint32_t remainder = writeVectorCount % wl;
                if (remainder > cl)
                    remainder = cl;
                sourceVectorCount = fullBlocks * cl + remainder;
            }
            uint32_t totalBytes = sourceVectorCount * bytesPerVector;
            totalBytes = (totalBytes + 3u) & ~3u;

            if (m_vu0Data && pos + totalBytes <= sizeBytes && vl == 0u)
            {
                uint32_t vuAddr = static_cast<uint32_t>(imm & 0x3FFu);
                if ((imm & 0x8000u) != 0u)
                    vuAddr = (vuAddr + (vif0_regs.tops & 0x3FFu)) & 0x3FFu;
                const uint8_t *srcBase = data + pos;
                uint32_t srcIndex = 0u;
                for (uint32_t writeIndex = 0; writeIndex < writeVectorCount; ++writeIndex)
                {
                    const uint32_t cyclePos = writeIndex % wl;
                    const bool sourceAvailable = (cl >= wl) || (cyclePos < cl);
                    uint32_t destVec = (cl >= wl) ? ((vuAddr + (writeIndex / wl) * cl + cyclePos) & 0x3FFu)
                                                  : ((vuAddr + writeIndex) & 0x3FFu);
                    const uint32_t destOff = destVec * 16u;
                    if (destOff + 16u > PS2_VU0_DATA_SIZE)
                    {
                        if (sourceAvailable && srcIndex < sourceVectorCount)
                            ++srcIndex;
                        continue;
                    }
                    if (!sourceAvailable || srcIndex >= sourceVectorCount)
                        continue;
                    const uint8_t *srcVec = srcBase + srcIndex * bytesPerVector;
                    ++srcIndex;
                    uint32_t lanes[4] = {0u, 0u, 0u, 0u};
                    std::memcpy(lanes, m_vu0Data + destOff, sizeof(lanes));
                    const uint32_t limit = (components > 4) ? 4u : static_cast<uint32_t>(components);
                    for (uint32_t c = 0; c < limit; ++c)
                    {
                        uint32_t scalar = 0u;
                        std::memcpy(&scalar, srcVec + c * 4u, sizeof(scalar));
                        lanes[c] = scalar;
                    }
                    _mm_storeu_si128(reinterpret_cast<__m128i *>(m_vu0Data + destOff), _mm_loadu_si128(reinterpret_cast<const __m128i *>(lanes)));
                }
            }
            pos += totalBytes;
            if (pos > sizeBytes)
                break;
            continue;
        }
        else
        {
            break;
        }
    }
}

void PS2Memory::processVIF1Data(uint32_t srcPhys, uint32_t sizeBytes)
{
    if (sizeBytes == 0u || srcPhys >= PS2_RAM_SIZE)
        return;

    const uint64_t requestedEnd = static_cast<uint64_t>(srcPhys) + static_cast<uint64_t>(sizeBytes);
    if (requestedEnd > static_cast<uint64_t>(PS2_RAM_SIZE))
        sizeBytes = PS2_RAM_SIZE - srcPhys;

    processVIF1Data(m_rdram + srcPhys, sizeBytes);
}

hl_nvu1::TransferFn hl_nvu1::g_transfer = nullptr;
uint8_t *hl_nvu1::g_vu1Code = nullptr;
uint8_t *hl_nvu1::g_vu1Data = nullptr;
hl_nvu1::CodeDirtyFn hl_nvu1::g_vu1CodeDirty = nullptr;

void PS2Memory::processVIF1Data(const uint8_t *data, uint32_t sizeBytes)
{
#if defined(PS2X_HEADLESS_HOST)
    hl_vuworker::sync();
#endif
    if (sizeBytes == 0u)
        return;
    // NSUN5: HL_VIF_DUMP records the transfer whole, and what the GIF gets until it returns is marked as coming from it
    struct VifDumpScope
    {
        bool on;
        ~VifDumpScope()
        {
            if (on)
                hl_vifdump::vif1End();
        }
    } vifDump{hl_vifdump::active()};
    if (vifDump.on)
        hl_vifdump::vif1Begin(data, sizeBytes);

    // NSUN5: NOMINUM_VU1=1, Nominum's VIF1 and VU1 instead of the code below (runtime/hl_nominum_vu1.h)
    if (hl_nvu1::g_transfer != nullptr)
    {
        static_assert(sizeof(VIFRegisters) == 23u * 4u, "Nominum's VIF1 takes the 23 words");
        const hl_nvu1::Shared shared{getVU1Code(), getVU1Data(), reinterpret_cast<uint32_t *>(&vif1_regs), &m_vif1PendingDirectQwc,
                                     &m_vif1PendingPath2ImageQwc, &m_vif1PendingPath2DirectHl, &m_path3Masked};
        const bool codeChanged = hl_nvu1::g_transfer(
            shared, data, sizeBytes,
            [](void *ctx, int path, const uint8_t *packet, uint32_t size, bool directHl)
            {
                static_cast<PS2Memory *>(ctx)->submitGifPacket(path == 1 ? GifPathId::Path1 : GifPathId::Path2, packet, size, true, directHl);
            },
            [](void *ctx, bool masked)
            {
                PS2Memory *const memory = static_cast<PS2Memory *>(ctx);
                const bool wasMasked = memory->m_path3Masked;
                memory->m_path3Masked = masked;
                if (wasMasked && !masked)
                    memory->flushMaskedPath3Packets();
            },
            this);
        if (codeChanged)
            m_vu1CodeGeneration.fetch_add(1u, std::memory_order_relaxed);
        return;
    }

    // DIRECT payload goes to PATH2. An IMAGE GIFtag can owe more data than its DIRECT carries: the GIF keeps waiting
    // for it, and the next DIRECT payloads (after their VIFcodes) supply it
    auto feedPath2 = [&](const uint8_t *payload, uint32_t qwCount, bool directHl)
    {
        if (m_vif1PendingPath2ImageQwc != 0u && qwCount != 0u)
        {
            const uint32_t chunkQw = std::min<uint32_t>(m_vif1PendingPath2ImageQwc, qwCount);
            std::vector<uint8_t> imagePacket(16u + static_cast<size_t>(chunkQw) * 16u, 0u);
            const uint64_t imageTag =
                static_cast<uint64_t>(chunkQw & 0x7FFFu) |
                ((m_vif1PendingPath2ImageQwc == chunkQw) ? (1ull << 15) : 0ull) |
                (static_cast<uint64_t>(kGifFmtImage) << 58);
            std::memcpy(imagePacket.data(), &imageTag, sizeof(imageTag));
            std::memcpy(imagePacket.data() + 16u, payload, static_cast<size_t>(chunkQw) * 16u);
            submitGifPacket(GifPathId::Path2, imagePacket.data(), static_cast<uint32_t>(imagePacket.size()), true, m_vif1PendingPath2DirectHl);

            payload += static_cast<size_t>(chunkQw) * 16u;
            qwCount -= chunkQw;
            m_vif1PendingPath2ImageQwc -= chunkQw;
            if (m_vif1PendingPath2ImageQwc == 0u)
                m_vif1PendingPath2DirectHl = false;
        }
        if (qwCount == 0u)
            return;

        submitGifPacket(GifPathId::Path2, payload, qwCount * 16u, true, directHl);
        const uint32_t pendingImageQw = pendingGifImageQwc(payload, qwCount * 16u, m_vif1PendingPath2DataQwc);
        if (pendingImageQw != 0u)
        {
            m_vif1PendingPath2ImageQwc = pendingImageQw;
            m_vif1PendingPath2DirectHl = directHl;
        }
    };

    uint32_t pos = 0;

    while (pos + 4 <= sizeBytes)
    {
        if (m_vif1PendingDirectQwc != 0u)
        {
            const uint32_t availableQw = (sizeBytes - pos) / 16u;
            if (availableQw == 0u)
            {
                break;
            }

            const uint32_t chunkQw = std::min<uint32_t>(m_vif1PendingDirectQwc, availableQw);
            feedPath2(data + pos, chunkQw, m_vif1PendingPath2DirectHl);
            pos += chunkQw * 16u;
            m_vif1PendingDirectQwc -= chunkQw;
            continue;
        }

        uint32_t cmd;
        memcpy(&cmd, data + pos, 4);
        pos += 4;

        uint8_t opcode = (cmd >> 24) & 0x7F;
        uint16_t imm = cmd & 0xFFFF;
        uint8_t num = (cmd >> 16) & 0xFF;
        const bool irq = (cmd & 0x80000000u) != 0u;

        // NSUN5: HL_VIF_LOG=N prints the first N VIF1 codes (offset in the transfer, code, opcode, num, imm);
        // HL_VIF_LOG=N@S starts S seconds after the first code
        static uint64_t s_vifLogDelay = 0;
        static const uint64_t s_vifLogLimit = []() -> uint64_t
        {
            const char *value = std::getenv("HL_VIF_LOG");
            if (value == nullptr)
                return 0ull;
            char *end = nullptr;
            const uint64_t limit = std::strtoull(value, &end, 10);
            if (end != nullptr && *end == '@')
                s_vifLogDelay = std::strtoull(end + 1, nullptr, 10);
            return limit;
        }();
        static const auto s_vifFirst = std::chrono::steady_clock::now();
        static uint64_t s_vifLogged = 0u;
        if (s_vifLogLimit != 0u &&
            std::chrono::steady_clock::now() - s_vifFirst >= std::chrono::seconds(s_vifLogDelay) &&
            s_vifLogged++ < s_vifLogLimit)
        {
            std::cerr << "[vif1] +0x" << std::hex << (pos - 4u) << "/0x" << sizeBytes << " code=0x" << cmd << " op=0x"
                      << static_cast<unsigned>(opcode) << " num=0x" << static_cast<unsigned>(num) << " imm=0x" << imm
                      << std::dec << std::endl;
        }

        // Track most-recent command for VIFn_CODE emulation.
        vif1_regs.code = cmd;
        vif1_regs.num = num;
        if (irq)
            vif1_regs.stat |= (1u << 11); // INT

        if (opcode == VIF_NOP)
        {
            continue;
        }
        else if (opcode == VIF_STCYCL)
        {
            vif1_regs.cycle = imm;
            continue;
        }
        else if (opcode == VIF_OFFSET)
        {
            // VIF double-buffer setup. OFFSET clears DBF and resets TOPS to BASE.
            // Do not rewrite BASE from the previous TOPS value.
            vif1_regs.ofst = imm & 0x3FFu;
            vif1_regs.tops = vif1_regs.base & 0x3FFu;
            vif1_regs.stat &= ~(1u << 7); // clear DBF
            continue;
        }
        else if (opcode == VIF_BASE)
        {
            // BASE only updates the base register. TOPS changes on OFFSET/MSCAL.
            vif1_regs.base = imm & 0x3FFu;
            continue;
        }
        else if (opcode == VIF_ITOP)
        {
            // ITOP VIFcode writes pending ITOPS; VU XITOP observes it after MSCAL/MSCNT.
            vif1_regs.itops = imm & 0x3FFu;
            continue;
        }
        else if (opcode == VIF_STMOD)
        {
            vif1_regs.mode = imm & 3u;
            continue;
        }
        else if (opcode == VIF_MSKPATH3)
        {
            // VIF command docs: MSKPATH3 uses IMMEDIATE bit 15.
            const bool wasMasked = m_path3Masked;
            m_path3Masked = (imm & 0x8000u) != 0u;
            if (wasMasked && !m_path3Masked)
                flushMaskedPath3Packets();
            continue;
        }
        else if (opcode == VIF_MARK)
        {
            vif1_regs.mark = imm;
            vif1_regs.stat |= (1u << 6); // MRK
            continue;
        }
        else if (opcode == VIF_FLUSHE || opcode == VIF_FLUSH || opcode == VIF_FLUSHA)
        {
            continue;
        }
        else if (opcode == VIF_MSCAL || opcode == VIF_MSCALF)
        {
            uint32_t startPC = (uint32_t)imm * 8u;

            const uint32_t runTop = vif1_regs.tops & 0x3FFu;
            const uint32_t runItop = vif1_regs.itops & 0x3FFu;
            vif1_regs.top = runTop;
            vif1_regs.itop = runItop;

            const bool dbf = (vif1_regs.stat & (1u << 7)) != 0u;
            if (dbf)
                vif1_regs.tops = vif1_regs.base & 0x3FFu;
            else
                vif1_regs.tops = (vif1_regs.base + vif1_regs.ofst) & 0x3FFu;
            vif1_regs.stat ^= (1u << 7); // toggle DBF

            if (m_vu1MscalCallback)
                m_vu1MscalCallback(startPC, runTop, runItop);
            continue;
        }
        else if (opcode == VIF_MSCNT)
        {
            const uint32_t runTop = vif1_regs.tops & 0x3FFu;
            const uint32_t runItop = vif1_regs.itops & 0x3FFu;
            vif1_regs.top = runTop;
            vif1_regs.itop = runItop;

            const bool dbf = (vif1_regs.stat & (1u << 7)) != 0u;
            if (dbf)
                vif1_regs.tops = vif1_regs.base & 0x3FFu;
            else
                vif1_regs.tops = (vif1_regs.base + vif1_regs.ofst) & 0x3FFu;
            vif1_regs.stat ^= (1u << 7); // toggle DBF

            if (m_vu1MscntCallback)
                m_vu1MscntCallback(runTop, runItop);
            continue;
        }
        else if (opcode == VIF_STMASK)
        {
            if (pos + 4 > sizeBytes)
                break;
            uint32_t maskValue = 0;
            std::memcpy(&maskValue, data + pos, sizeof(maskValue));
            vif1_regs.mask = maskValue;
            pos += 4;
            continue;
        }
        else if (opcode == VIF_STROW)
        {
            if (pos + 16 > sizeBytes)
                break;
            std::memcpy(vif1_regs.row, data + pos, 16);
            pos += 16;
            continue;
        }
        else if (opcode == VIF_STCOL)
        {
            if (pos + 16 > sizeBytes)
                break;
            std::memcpy(vif1_regs.col, data + pos, 16);
            pos += 16;
            continue;
        }
        else if (opcode == VIF_MPG)
        {
            uint32_t destAddr = (uint32_t)imm * 8u;
            const uint32_t instructionCount = (num == 0u) ? 256u : static_cast<uint32_t>(num);
            const uint32_t mpgBytes = instructionCount * 8u;
            if (g_hlVuCap != nullptr) // HLB_VU1CAP: the MPGs between the starts (PCSX2 bench's 0xA5 record, after == 3)
            {
                std::lock_guard<std::mutex> lock(g_hlGifCapMutex);
                if (g_hlVuCap != nullptr)
                {
                    const uint32_t h[6] = {0xA5u, 16u, 0xC0000000u, destAddr, mpgBytes / 4u, 3u};
                    std::fwrite(h, 4, 6, g_hlVuCap);
                }
            }
            if (m_vu1Code && destAddr < PS2_VU1_CODE_SIZE && mpgBytes > 0)
            {
                uint32_t copyBytes = mpgBytes;
                if (destAddr + copyBytes > PS2_VU1_CODE_SIZE)
                    copyBytes = PS2_VU1_CODE_SIZE - destAddr;
                if (pos + copyBytes <= sizeBytes)
                {
                    std::memcpy(m_vu1Code + destAddr, data + pos, copyBytes);
                    markVU1CodeModified();
                }
            }
            pos += mpgBytes;
            if (pos > sizeBytes)
                break;
            continue;
        }
        else if (opcode == VIF_DIRECT || opcode == VIF_DIRECTHL)
        {
            uint32_t qwCount = imm;
            if (qwCount == 0)
                qwCount = 65536;
            const uint32_t availableQw = (sizeBytes - pos) / 16u;
            const bool truncated = qwCount > availableQw;
            if (qwCount > availableQw)
                qwCount = availableQw;

            const bool directHl = (opcode == VIF_DIRECTHL);
            if (qwCount > 0)
                feedPath2(data + pos, qwCount, directHl);

            pos += qwCount * 16;
            if (truncated)
            {
                // the rest of this DIRECT's payload comes with the next transfer
                m_vif1PendingDirectQwc = (imm == 0u ? 65536u : static_cast<uint32_t>(imm)) - qwCount;
                if (m_vif1PendingPath2ImageQwc == 0u)
                    m_vif1PendingPath2DirectHl = directHl;
                pos = sizeBytes;
                break;
            }
            continue;
        }
        else if ((opcode & 0x60) == 0x60)
        {
            uint8_t vn = (opcode >> 2) & 0x3;
            uint8_t vl = opcode & 0x3;
            const bool maskEnable = (opcode & 0x10u) != 0u;
            int components = vn + 1;
            int bitsPerComponent = 32;
            switch (vl)
            {
            case 0:
                bitsPerComponent = 32;
                break;
            case 1:
                bitsPerComponent = 16;
                break;
            case 2:
                bitsPerComponent = 8;
                break;
            case 3:
                bitsPerComponent = (vn == 3) ? 4 : 16;
                break;
            default:
                break;
            }
            int bitsPerVector = (vl == 3 && vn == 3) ? 16 : (components * bitsPerComponent);
            uint32_t bytesPerVector = (bitsPerVector + 7) / 8;
            // UNPACK semantics: NUM is 8-bit and NUM==0 means 256 vectors (writes).
            const uint32_t writeVectorCount = (num == 0u) ? 256u : static_cast<uint32_t>(num);

            // STCYCL controls write cycles for UNPACK.
            uint32_t cl = vif1_regs.cycle & 0xFFu;
            uint32_t wl = (vif1_regs.cycle >> 8) & 0xFFu;
            if (cl == 0u)
                cl = 1u;
            if (wl == 0u)
                wl = 1u;

            uint32_t sourceVectorCount = writeVectorCount;
            if (cl < wl)
            {
                const uint32_t fullBlocks = writeVectorCount / wl;
                uint32_t remainder = writeVectorCount % wl;
                if (remainder > cl)
                    remainder = cl;
                sourceVectorCount = fullBlocks * cl + remainder;
            }

            uint32_t totalBytes = sourceVectorCount * bytesPerVector;
            totalBytes = (totalBytes + 3) & ~3u;

            uint32_t vuAddr = (uint32_t)imm & 0x3FFu;
            if ((imm & 0x8000u) != 0u)
                vuAddr = (vuAddr + (vif1_regs.tops & 0x3FFu)) & 0x3FFu;

            const bool zeroExtend = (imm & 0x4000u) != 0u;

            // NSUN5: what V2 and V3 put in Z and W, as the hardware does (PCSX2's Vif_UnpackSSE.cpp, "tested on ps2").
            // V2 writes X Y X Y, except V2-32 with its data at an odd word of the packet's quadword, which gets W 0. V3
            // reads a fourth component (the next one in the stream) into W, and keeps it only for some vectors, by the
            // vector's index and where the data starts in the quadword (`aligned`: words to the quadword's end, 1..4).
            const uint32_t startWord = (pos / 4u) & 3u;
            const uint32_t aligned = startWord == 0u ? 4u : startWord;
            const auto v3KeepsW = [vl, aligned](uint32_t index) -> bool
            {
                if (vl == 0u)
                    return (index & 1u) == (aligned & 1u);
                if (vl == 2u)
                    return index + 1u == (aligned & 1u);
                const uint32_t it = index + 1u;
                return !((it & 1u) == 0u && (((it / 4u) + 1u + (4u - aligned)) & 3u) == 0u);
            };
            const bool v2ZeroW = vl == 0u && (aligned & 1u) != 0u;

            // The formats of a game's geometry, with no mask, no row added and every source vector present: the same
            // result as the general loop below (lanes past the format's components keep what the memory had, a
            // single component goes to all four), without deciding all of that again for each field of each vector.
            if (m_vu1Data && totalBytes > 0 && pos + totalBytes <= sizeBytes && !maskEnable && (vif1_regs.mode & 3u) == 0u && cl >= wl && vl != 3u)
            {
                const uint8_t *src = data + pos;
                const uint8_t *const dataEnd = data + sizeBytes;
                uint32_t index = 0u; // (the source vector, for V3's W)
                uint8_t *const vu = m_vu1Data;
                const uint32_t skip = cl - wl;
                const auto run = [&](auto one, uint32_t step)
                {
                    uint32_t dest = vuAddr;
                    uint32_t inCycle = 0u;
                    for (uint32_t i = 0u; i < writeVectorCount; ++i)
                    {
                        one(vu + (dest & 0x3FFu) * 16u, src);
                        src += step;
                        ++dest;
                        if (++inCycle == wl)
                        {
                            inCycle = 0u;
                            dest += skip;
                        }
                    }
                };
                const auto put = [](uint8_t *out, uint32_t lane, uint32_t value) { std::memcpy(out + lane * 4u, &value, 4); };
                const auto get16 = [zeroExtend](const uint8_t *p) -> uint32_t
                {
                    uint16_t raw;
                    std::memcpy(&raw, p, 2);
                    return zeroExtend ? static_cast<uint32_t>(raw) : static_cast<uint32_t>(static_cast<int32_t>(static_cast<int16_t>(raw)));
                };
                const auto get8 = [zeroExtend](const uint8_t *p) -> uint32_t
                {
                    return zeroExtend ? static_cast<uint32_t>(*p) : static_cast<uint32_t>(static_cast<int32_t>(static_cast<int8_t>(*p)));
                };
                switch ((static_cast<uint32_t>(vl) << 2) | vn)
                {
                case 0: // V1-32
                    run([&](uint8_t *o, const uint8_t *p) { for (uint32_t c = 0u; c < 4u; ++c) std::memcpy(o + c * 4u, p, 4); }, 4u);
                    break;
                case 1: // V2-32
                    run([&](uint8_t *o, const uint8_t *p) { std::memcpy(o, p, 8); std::memcpy(o + 8, p, 4); if (v2ZeroW) put(o, 3u, 0u); else std::memcpy(o + 12, p + 4, 4); }, 8u);
                    break;
                case 2: // V3-32
                    run([&](uint8_t *o, const uint8_t *p) { std::memcpy(o, p, 12); uint32_t w = 0u; if (v3KeepsW(index) && p + 16 <= dataEnd) std::memcpy(&w, p + 12, 4); put(o, 3u, w); ++index; }, 12u);
                    break;
                case 3: // V4-32
                    run([&](uint8_t *o, const uint8_t *p) { std::memcpy(o, p, 16); }, 16u);
                    break;
                case 4: // V1-16
                    run([&](uint8_t *o, const uint8_t *p) { const uint32_t v = get16(p); for (uint32_t c = 0u; c < 4u; ++c) put(o, c, v); }, 2u);
                    break;
                case 5: // V2-16
                    run([&](uint8_t *o, const uint8_t *p) { put(o, 0u, get16(p)); put(o, 1u, get16(p + 2)); put(o, 2u, get16(p)); put(o, 3u, get16(p + 2)); }, 4u);
                    break;
                case 6: // V3-16
                    run([&](uint8_t *o, const uint8_t *p) { put(o, 0u, get16(p)); put(o, 1u, get16(p + 2)); put(o, 2u, get16(p + 4)); put(o, 3u, (v3KeepsW(index) && p + 8 <= dataEnd) ? get16(p + 6) : 0u); ++index; }, 6u);
                    break;
                case 7: // V4-16
                    run([&](uint8_t *o, const uint8_t *p) { for (uint32_t c = 0u; c < 4u; ++c) put(o, c, get16(p + c * 2u)); }, 8u);
                    break;
                case 8: // V1-8
                    run([&](uint8_t *o, const uint8_t *p) { const uint32_t v = get8(p); for (uint32_t c = 0u; c < 4u; ++c) put(o, c, v); }, 1u);
                    break;
                case 9: // V2-8
                    run([&](uint8_t *o, const uint8_t *p) { put(o, 0u, get8(p)); put(o, 1u, get8(p + 1)); put(o, 2u, get8(p)); put(o, 3u, get8(p + 1)); }, 2u);
                    break;
                case 10: // V3-8
                    run([&](uint8_t *o, const uint8_t *p) { put(o, 0u, get8(p)); put(o, 1u, get8(p + 1)); put(o, 2u, get8(p + 2)); put(o, 3u, (v3KeepsW(index) && p + 4 <= dataEnd) ? get8(p + 3) : 0u); ++index; }, 3u);
                    break;
                default: // V4-8
                    run([&](uint8_t *o, const uint8_t *p) { for (uint32_t c = 0u; c < 4u; ++c) put(o, c, get8(p + c)); }, 4u);
                    break;
                }
                pos += totalBytes;
                if (pos > sizeBytes)
                    break;
                continue;
            }

            if (m_vu1Data && totalBytes > 0 && pos + totalBytes <= sizeBytes)
            {
                const uint8_t *srcBase = data + pos;
                uint32_t srcIndex = 0u;
                for (uint32_t writeIndex = 0; writeIndex < writeVectorCount; ++writeIndex)
                {
                    const uint32_t cyclePos = writeIndex % wl;
                    const bool sourceAvailable = (cl >= wl) || (cyclePos < cl);

                    uint32_t destVec = 0;
                    if (cl >= wl)
                    {
                        destVec = (vuAddr + (writeIndex / wl) * cl + cyclePos) & 0x3FFu;
                    }
                    else
                    {
                        destVec = (vuAddr + writeIndex) & 0x3FFu;
                    }

                    uint32_t destOff = destVec * 16u;
                    if (destOff + 16u > PS2_VU1_DATA_SIZE)
                    {
                        if (sourceAvailable && srcIndex < sourceVectorCount)
                            ++srcIndex;
                        continue;
                    }

                    uint32_t lanes[4] = {0u, 0u, 0u, 0u};
                    std::memcpy(lanes, m_vu1Data + destOff, sizeof(lanes));
                    uint32_t decompressed[4] = {lanes[0], lanes[1], lanes[2], lanes[3]};
                    bool decoded = false;

                    const uint8_t *srcVec = nullptr;
                    if (sourceAvailable && srcIndex < sourceVectorCount)
                    {
                        srcVec = srcBase + srcIndex * bytesPerVector;
                        ++srcIndex;
                        decoded = true;
                    }

                    auto extend16 = [&](uint16_t raw) -> uint32_t
                    {
                        if (zeroExtend)
                            return static_cast<uint32_t>(raw);
                        return static_cast<uint32_t>(static_cast<int32_t>(static_cast<int16_t>(raw)));
                    };

                    auto extend8 = [&](uint8_t raw) -> uint32_t
                    {
                        if (zeroExtend)
                            return static_cast<uint32_t>(raw);
                        return static_cast<uint32_t>(static_cast<int32_t>(static_cast<int8_t>(raw)));
                    };

                    bool handledFormat = true;
                    if (!decoded)
                    {
                        handledFormat = false;
                    }
                    else if (vl == 0u)
                    {
                        if (components == 1)
                        {
                            uint32_t scalar = 0;
                            std::memcpy(&scalar, srcVec, sizeof(scalar));
                            decompressed[0] = scalar;
                            decompressed[1] = scalar;
                            decompressed[2] = scalar;
                            decompressed[3] = scalar;
                        }
                        else
                        {
                            const uint32_t limit = (components > 4) ? 4u : static_cast<uint32_t>(components);
                            for (uint32_t c = 0; c < limit; ++c)
                            {
                                uint32_t scalar = 0;
                                std::memcpy(&scalar, srcVec + c * 4u, sizeof(scalar));
                                decompressed[c] = scalar;
                            }
                        }
                    }
                    else if (vl == 1u)
                    {
                        if (components == 1)
                        {
                            uint16_t raw = 0;
                            std::memcpy(&raw, srcVec, sizeof(raw));
                            const uint32_t scalar = extend16(raw);
                            decompressed[0] = scalar;
                            decompressed[1] = scalar;
                            decompressed[2] = scalar;
                            decompressed[3] = scalar;
                        }
                        else
                        {
                            const uint32_t limit = (components > 4) ? 4u : static_cast<uint32_t>(components);
                            for (uint32_t c = 0; c < limit; ++c)
                            {
                                uint16_t raw = 0;
                                std::memcpy(&raw, srcVec + c * 2u, sizeof(raw));
                                decompressed[c] = extend16(raw);
                            }
                        }
                    }
                    else if (vl == 2u)
                    {
                        if (components == 1)
                        {
                            const uint32_t scalar = extend8(srcVec[0]);
                            decompressed[0] = scalar;
                            decompressed[1] = scalar;
                            decompressed[2] = scalar;
                            decompressed[3] = scalar;
                        }
                        else
                        {
                            const uint32_t limit = (components > 4) ? 4u : static_cast<uint32_t>(components);
                            for (uint32_t c = 0; c < limit; ++c)
                            {
                                decompressed[c] = extend8(srcVec[c]);
                            }
                        }
                    }
                    else if (vl == 3u && vn == 3u)
                    {
                        // V4-5: packed color-like format in a single 16-bit value.
                        uint16_t packed = 0;
                        std::memcpy(&packed, srcVec, sizeof(packed));
                        decompressed[0] = packed & 0x1Fu;
                        decompressed[1] = (packed >> 5) & 0x1Fu;
                        decompressed[2] = (packed >> 10) & 0x1Fu;
                        decompressed[3] = (packed >> 15) & 0x01u;
                    }
                    else
                    {
                        handledFormat = false;
                    }
                    // NSUN5: Z and W of V2 and V3 (see v3KeepsW above)
                    if (handledFormat && decoded && vl != 3u)
                    {
                        if (components == 2)
                        {
                            decompressed[2] = decompressed[0];
                            decompressed[3] = v2ZeroW ? 0u : decompressed[1];
                        }
                        else if (components == 3)
                        {
                            const uint32_t cb = (vl == 0u) ? 4u : (vl == 1u) ? 2u : 1u;
                            const uint8_t *w = srcVec + 3u * cb;
                            decompressed[3] = 0u;
                            if (v3KeepsW(srcIndex - 1u) && w + cb <= data + sizeBytes)
                            {
                                if (vl == 0u)
                                    std::memcpy(&decompressed[3], w, 4);
                                else if (vl == 1u)
                                {
                                    uint16_t raw = 0;
                                    std::memcpy(&raw, w, 2);
                                    decompressed[3] = extend16(raw);
                                }
                                else
                                    decompressed[3] = extend8(*w);
                            }
                        }
                    }

                    // Unknown compressed format fallback: preserve legacy raw-copy behavior.
                    if (!handledFormat && decoded && !maskEnable && (vif1_regs.mode == 0u || vif1_regs.mode == 3u))
                    {
                        uint32_t copyBytes = (bytesPerVector < 16u) ? bytesPerVector : 16u;
                        std::memcpy(m_vu1Data + destOff, srcVec, copyBytes);
                        continue;
                    }

                    const bool canAdd = (vl != 3u || vn != 3u);
                    const uint32_t mode = vif1_regs.mode & 3u;
                    const uint32_t colIdx = (cyclePos > 3u) ? 3u : cyclePos;
                    const uint32_t maskCycle = (cyclePos > 3u) ? 3u : cyclePos;

                    for (uint32_t field = 0u; field < 4u; ++field)
                    {
                        uint32_t maskSpec = 0u;
                        if (maskEnable)
                        {
                            const uint32_t shift = ((maskCycle * 4u) + field) * 2u;
                            maskSpec = (vif1_regs.mask >> shift) & 0x3u;
                        }

                        // In fill-write cycles with suspended source reads, treat raw-data selections as row-fill.
                        if (!decoded && maskSpec == 0u)
                            maskSpec = 1u;

                        uint32_t writeVal = lanes[field];
                        if (maskSpec == 0u)
                        {
                            if (handledFormat)
                            {
                                writeVal = decompressed[field];
                                if (canAdd && (mode == 1u || mode == 2u))
                                {
                                    writeVal = writeVal + vif1_regs.row[field];
                                    if (mode == 2u)
                                        vif1_regs.row[field] = writeVal;
                                }
                            }
                        }
                        else if (maskSpec == 1u)
                        {
                            writeVal = vif1_regs.row[field];
                        }
                        else if (maskSpec == 2u)
                        {
                            writeVal = vif1_regs.col[colIdx];
                        }
                        else
                        {
                            continue; // write-protect
                        }

                        lanes[field] = writeVal;
                    }

                    std::memcpy(m_vu1Data + destOff, lanes, sizeof(lanes));
                }
            }
            pos += totalBytes;

            if (pos > sizeBytes)
                break;
            continue;
        }
        else
        {
            continue;
        }
    }
}
