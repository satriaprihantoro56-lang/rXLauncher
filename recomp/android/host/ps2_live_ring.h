#pragma once

#include <cstdint>
#include <string>

#if defined(__APPLE__)
#include <os/os_sync_wait_on_address.h>
#elif defined(__EMSCRIPTEN__)
#include <emscripten/threading.h>
#elif defined(__linux__)
#include <climits>
#include <ctime>
#include <linux/futex.h>
#include <sys/syscall.h>
#include <unistd.h>
#endif

namespace ps2live
{
    constexpr uint32_t kMagic = 0x50324C52u;
    constexpr uint32_t kVersion = 2u;
    constexpr uint64_t kDefaultCapacity = 256ull << 20;

    constexpr const wchar_t *kMappingName = L"Local\\PS2RecompGsLiveRing";
    constexpr const wchar_t *kDataEventName = L"Local\\PS2RecompGsLiveData";
    constexpr const wchar_t *kSpaceEventName = L"Local\\PS2RecompGsLiveSpace";

    struct alignas(64) RingHeader
    {
        uint32_t magic;
        uint32_t version;
        uint64_t capacity;
        volatile int64_t writePos;
        alignas(64) volatile int64_t readPos;
        alignas(64) volatile uint32_t producerAlive;
        volatile uint32_t consumerAlive;
        volatile uint32_t consumerQuit;
        volatile uint32_t padButtons;
        volatile uint32_t padAxes;
        volatile uint32_t padSequence;
        volatile uint32_t hostMenuOpen;
        volatile uint32_t consumerFlags;
        volatile uint32_t consumerWaiting;
        volatile uint32_t producerFlags;
        volatile uint32_t producerWaiting;
    };

    inline std::wstring objectName(const wchar_t *base, const std::wstring &suffix)
    {
        return suffix.empty() ? std::wstring(base) : std::wstring(base) + L"_" + suffix;
    }

    inline uint8_t *ringData(RingHeader *header)
    {
        return reinterpret_cast<uint8_t *>(header) + sizeof(RingHeader);
    }

#if !defined(_WIN32)
    constexpr const char *kPosixMappingName = "/ps2lr";

    struct alignas(64) RingEvents
    {
        alignas(64) uint32_t data;
        alignas(64) uint32_t space;
        alignas(64) uint32_t readback;
        uint32_t readbackSeq;
        uint32_t readbackBytes;
    };
    constexpr uint64_t kReadbackCapacity = 8ull << 20;

    inline std::string objectName(const char *base, const std::string &suffix)
    {
        return suffix.empty() ? std::string(base) : std::string(base) + "_" + suffix;
    }

    inline uint64_t mappingSize(uint64_t capacity)
    {
        return sizeof(RingHeader) + capacity + sizeof(RingEvents) + kReadbackCapacity;
    }

    inline RingEvents *ringEvents(RingHeader *header)
    {
        return reinterpret_cast<RingEvents *>(ringData(header) + header->capacity);
    }

    inline uint8_t *readbackData(RingHeader *header)
    {
        return reinterpret_cast<uint8_t *>(ringEvents(header)) + sizeof(RingEvents);
    }

    inline void eventSet(uint32_t *word)
    {
        __atomic_store_n(word, 1u, __ATOMIC_SEQ_CST);
#if defined(__APPLE__)
        os_sync_wake_by_address_any(word, sizeof(*word), OS_SYNC_WAKE_BY_ADDRESS_SHARED);
#elif defined(__EMSCRIPTEN__)
        emscripten_futex_wake(word, 1);
#elif defined(__linux__)
        syscall(SYS_futex, word, FUTEX_WAKE, 1, nullptr, nullptr, 0);
#endif
    }

    inline bool eventWait(uint32_t *word, uint32_t timeoutMs)
    {
        if (__atomic_exchange_n(word, 0u, __ATOMIC_ACQ_REL) != 0u)
            return true;
#if defined(__APPLE__)
        os_sync_wait_on_address_with_timeout(word, 0u, sizeof(*word), OS_SYNC_WAIT_ON_ADDRESS_SHARED,
                                             OS_CLOCK_MACH_ABSOLUTE_TIME, static_cast<uint64_t>(timeoutMs) * 1000000ull);
#elif defined(__EMSCRIPTEN__)
        emscripten_futex_wait(word, 0u, static_cast<double>(timeoutMs));
#elif defined(__linux__)
        const timespec timeout{static_cast<time_t>(timeoutMs / 1000u), static_cast<long>(timeoutMs % 1000u) * 1000000l};
        syscall(SYS_futex, word, FUTEX_WAIT, 0, &timeout, nullptr, 0);
#endif
        return __atomic_exchange_n(word, 0u, __ATOMIC_ACQ_REL) != 0u;
    }
#endif
}
