#pragma once
#include <algorithm>
#include <chrono>
#include <cstring>
#include "hlgs_interp.h"
#include "hlgs_stream.h"
#include "ps2_live_ring.h"

namespace hlgs
{
    class RingSource final : public ByteSource
    {
    public:
        explicit RingSource(ps2live::RingHeader *r) : m_r(r), m_data(ps2live::ringData(r)), m_cap(r->capacity)
        {
            __atomic_or_fetch(&m_r->consumerFlags, 3u, __ATOMIC_RELEASE);
            __atomic_store_n(&m_r->consumerAlive, 1u, __ATOMIC_RELEASE);
        }
        ~RingSource() override { __atomic_store_n(&m_r->consumerAlive, 0u, __ATOMIC_RELEASE); }

        uint64_t available() override
        {
            return static_cast<uint64_t>(__atomic_load_n(&m_r->writePos, __ATOMIC_ACQUIRE) - m_r->readPos);
        }
        void peek(uint64_t skip, void *dst, uint64_t size) override
        {
            uint8_t *out = static_cast<uint8_t *>(dst);
            uint64_t pos = static_cast<uint64_t>(m_r->readPos) + skip;
            while (size)
            {
                const uint64_t off = pos % m_cap, chunk = std::min(size, m_cap - off);
                std::memcpy(out, m_data + off, chunk);
                out += chunk; pos += chunk; size -= chunk;
            }
        }
        void consume(uint64_t size) override
        {
            __atomic_store_n(&m_r->readPos, m_r->readPos + static_cast<int64_t>(size), __ATOMIC_RELEASE);
            __atomic_thread_fence(__ATOMIC_SEQ_CST);
            if (m_r->producerWaiting)
                ps2live::eventSet(&ps2live::ringEvents(m_r)->space);
        }
        bool wait(uint64_t bytes, uint32_t ms) override
        {
            if (available() >= bytes)
                return true;
            m_r->consumerWaiting = 1u;
            __atomic_thread_fence(__ATOMIC_SEQ_CST);
            if (available() < bytes)
            {
                const auto from = std::chrono::steady_clock::now();
                ps2live::eventWait(&ps2live::ringEvents(m_r)->data, ms);
                g_gsIdleUs.fetch_add(static_cast<uint64_t>(std::chrono::duration_cast<std::chrono::microseconds>(
                                         std::chrono::steady_clock::now() - from).count()),
                                     std::memory_order_relaxed);
            }
            m_r->consumerWaiting = 0u;
            return available() >= bytes;
        }
        bool quit() override { return m_r->consumerQuit != 0; }

        void requestQuit() { m_r->consumerQuit = 1; }

        void readback(const uint8_t *data, uint32_t bytes)
        {
            ps2live::RingEvents *ev = ps2live::ringEvents(m_r);
            const uint32_t n = static_cast<uint32_t>(std::min<uint64_t>(bytes, ps2live::kReadbackCapacity));
            std::memcpy(ps2live::readbackData(m_r), data, n);
            ev->readbackBytes = n;
            __atomic_add_fetch(&ev->readbackSeq, 1u, __ATOMIC_RELEASE);
            ps2live::eventSet(&ev->readback);
        }

    private:
        ps2live::RingHeader *m_r;
        uint8_t *m_data;
        uint64_t m_cap;
    };
}
