#include "runtime/hl_perf.h"
#include "runtime/gs/ps2_gif_arbiter.h"
#if defined(PS2X_HEADLESS_HOST)
#include "runtime/gs/hl_gs_live.h"
#endif
#include <algorithm>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <mutex>

GifArbiter::GifArbiter(ProcessPacketFn processFn)
    : m_processFn(std::move(processFn))
{
}

bool GifArbiter::isImagePacket(const uint8_t *data, uint32_t sizeBytes)
{
    if (!data || sizeBytes < 16u)
        return false;

    uint64_t tagLo = 0;
    std::memcpy(&tagLo, data, sizeof(tagLo));
    const uint8_t flg = static_cast<uint8_t>((tagLo >> 58) & 0x3u);
    // FLG=3 ("disabled" in the GS manual) behaves exactly like IMAGE: NLOOP qwords of image data.
    return flg == 2u || flg == 3u;
}

void GifArbiter::submit(GifPathId pathId, const uint8_t *data, uint32_t sizeBytes, bool path2DirectHl)
{
    if (!data || sizeBytes < 16 || !m_processFn)
        return;

    GifArbiterPacket pkt;
    pkt.pathId = pathId;
    pkt.path2DirectHl = (pathId == GifPathId::Path2) && path2DirectHl;
    pkt.path3Image = (pathId == GifPathId::Path3) && isImagePacket(data, sizeBytes);
    pkt.data.resize(sizeBytes);
    std::memcpy(pkt.data.data(), data, sizeBytes);
    m_queue.push_back(std::move(pkt));
}

namespace
{
    // A GIF tag's data may come in the path's next transfer: sceGsExecLoadImage sends the setup and the IMAGE tag in one
    // normal-mode DMA and the pixels in a second one, as the GIF keeps each path's tag across transfers. The GS walks each
    // packet from a tag, so per path: an unfinished tag is held for the path's next packet, and IMAGE data still owed gets
    // a tag of its own (the GS keeps the transfer's position). PATH2 (VIF DIRECT) too, for PACKED and REGLIST only: the
    // game sends long A+D lists in DIRECTs of 33 qwords, the tag in the first and its data going on in the next ones (Hinata's
    // awakening, 2026-11-13). Cut there, the rest read as tags and IMAGE data: textures in the wrong place, the HUD gone.
    // (An IMAGE the DIRECT leaves owing gets its tag from the VIF1 interpreter.) The "stray qwords that read as unfinished
    // tags" that once kept PATH2 out of here were those continuations; a tag wanting more than kHoldMax is not held.
    struct PathCarry
    {
        std::vector<uint8_t> hold;
        uint32_t imageLeft = 0; // qwords
    };
    std::mutex g_carryMutex;
    PathCarry g_carry[4];
    std::vector<uint8_t> g_join;
    const bool g_carryLog = std::getenv("HL_GIFCARRY_LOG") != nullptr;
    constexpr uint64_t kHoldMax = 64u << 10; // bytes of a PATH2 tag's data held for the next DIRECT
}

static void deliverCarried(const GifArbiter::ProcessPacketFn &processGs, GifPathId pathId, const uint8_t *data, uint32_t sizeBytes)
{
    // (the Android GS, hl_gslive, gets the same pieces: whole tags, an IMAGE's later data with a tag of its own)
    const auto process = [&processGs, pathId](const uint8_t *d, uint32_t n)
    {
#if defined(PS2X_HEADLESS_HOST)
        hl_gslive::transfer(static_cast<int>(pathId), d, n);
#endif
        processGs(d, n);
    };
    if (pathId == GifPathId::Path1)
    {
        process(data, sizeBytes);
        return;
    }
    const bool path3 = pathId == GifPathId::Path3;
    std::lock_guard<std::mutex> lock(g_carryMutex);
    PathCarry &c = g_carry[static_cast<uint8_t>(pathId) & 3u];
    if (c.imageLeft != 0u)
    {
        const uint32_t q = std::min<uint32_t>(c.imageLeft, sizeBytes / 16u);
        if (q != 0u)
        {
            std::vector<uint8_t> img(16u + q * 16u);
            const uint64_t tag = static_cast<uint64_t>(q) | (2ull << 58);
            std::memcpy(img.data(), &tag, 8);
            std::memset(img.data() + 8, 0, 8);
            std::memcpy(img.data() + 16, data, q * 16u);
            process(img.data(), static_cast<uint32_t>(img.size()));
            c.imageLeft -= q;
            data += q * 16u;
            sizeBytes -= q * 16u;
        }
        if (sizeBytes < 16u)
            return;
    }
    if (!c.hold.empty())
    {
        g_join.assign(c.hold.begin(), c.hold.end());
        g_join.insert(g_join.end(), data, data + sizeBytes);
        c.hold.clear();
        data = g_join.data();
        sizeBytes = static_cast<uint32_t>(g_join.size());
    }
    uint32_t off = 0;
    while (off + 16u <= sizeBytes)
    {
        uint64_t lo = 0;
        std::memcpy(&lo, data + off, 8);
        const uint64_t nloop = lo & 0x7FFFu;
        const uint32_t flg = static_cast<uint32_t>((lo >> 58) & 3u);
        const uint64_t nreg = ((lo >> 60) & 0xFu) ? ((lo >> 60) & 0xFu) : 16u;
        const uint64_t payload = flg == 0u ? nloop * nreg * 16u : flg == 1u ? ((nloop * nreg + 1u) & ~1ull) * 8u : nloop * 16u;
        if (off + 16u + payload <= sizeBytes)
        {
            off += static_cast<uint32_t>(16u + payload);
            continue;
        }
        const uint32_t have = sizeBytes - off - 16u;
        if (g_carryLog)
            std::fprintf(stderr, "[gifcarry] path %u size %u: tag at %u flg %u nloop %u, %u of %u bytes\n", static_cast<unsigned>(pathId),
                         sizeBytes, off, flg, static_cast<unsigned>(nloop), have, static_cast<unsigned>(payload));
        if (!path3 && (flg >= 2u || payload > kHoldMax))
        {
            process(data, sizeBytes);
            return;
        }
        if (flg >= 2u && have >= 16u)
        {
            c.imageLeft = static_cast<uint32_t>(nloop - have / 16u);
            process(data, sizeBytes - have % 16u);
            return;
        }
        std::vector<uint8_t> tail(data + off, data + sizeBytes);
        if (off != 0u)
            process(data, off);
        c.hold = std::move(tail);
        return;
    }
    process(data, sizeBytes);
}

void GifArbiter::processNow(GifPathId pathId, const uint8_t *data, uint32_t sizeBytes)
{
    if (!data || sizeBytes < 16 || !m_processFn)
        return;
    hl_perf::Scope parse(hl_perf::kGifParse);
    deliverCarried(m_processFn, pathId, data, sizeBytes);
}

void GifArbiter::drain()
{
    if (!m_processFn)
        return;

    std::stable_sort(m_queue.begin(), m_queue.end(),
                     [](const GifArbiterPacket &a, const GifArbiterPacket &b)
                     {
                         // DIRECTHL cannot preempt PATH3 IMAGE transfers.
                         if (a.path2DirectHl != b.path2DirectHl || a.path3Image != b.path3Image)
                         {
                             if (a.path3Image && b.path2DirectHl)
                                 return true;
                             if (a.path2DirectHl && b.path3Image)
                                 return false;
                         }
                         return pathPriority(a.pathId) < pathPriority(b.pathId);
                     });

    for (size_t i = 0; i < m_queue.size(); ++i)
    {
        auto &pkt = m_queue[i];
        if (!pkt.data.empty())
        {
            hl_perf::Scope parse(hl_perf::kGifParse);
            deliverCarried(m_processFn, pkt.pathId, pkt.data.data(), static_cast<uint32_t>(pkt.data.size()));
        }
    }
    m_queue.clear();
}

uint8_t GifArbiter::pathPriority(GifPathId id)
{
    return static_cast<uint8_t>(id);
}
