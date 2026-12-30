#pragma once
// NSUN5 (Android): the VIF1 and GIF channels on their own thread (src/lib/hl_vu_worker.cpp).
#include <cstdint>
#include <functional>
#include <new>
#include <utility>
#include <vector>

class PS2Memory;

namespace hl_vuworker
{
    // A byte vector whose resize leaves the new bytes as they are: the transfers' buffers are filled with memcpy right
    // after, and zeroing them first (to the capacity, each chain) was 4% of the game thread on the RG Cube (2026-11-12)
    template <class T>
    struct NoInitAlloc : std::allocator<T>
    {
        template <class U>
        struct rebind { using other = NoInitAlloc<U>; };
        NoInitAlloc() noexcept = default;
        template <class U>
        NoInitAlloc(const NoInitAlloc<U> &) noexcept {}
        template <class U>
        void construct(U *p) noexcept { ::new (static_cast<void *>(p)) U; }
        template <class U, class... A>
        void construct(U *p, A &&...a) { ::new (static_cast<void *>(p)) U(std::forward<A>(a)...); }
    };
    using Bytes = std::vector<uint8_t, NoInitAlloc<uint8_t>>;

    enum class Kind : uint8_t
    {
        Vif1, // a VIF1 transfer, already copied out of the guest's memory
        Gif,  // a PATH3 transfer, the same
        Call, // in order with the transfers: a vsync
    };

    bool enabled();                                 // HL_VUWORKER=0: everything on the game thread
    bool onWorker();                                // this thread is the worker
    void post(PS2Memory *memory, Kind kind, Bytes &&data);
    void postCall(std::function<void()> call, bool frameEnd);
    void sync();                                    // back when the worker has done everything posted (no-op on the worker)
    bool busy();                                    // something posted is not done yet (false on the worker)
    Bytes takeBuffer();              // an emptied buffer to fill, with its capacity
}
