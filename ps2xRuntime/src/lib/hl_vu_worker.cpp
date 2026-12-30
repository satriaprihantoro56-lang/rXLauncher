// NSUN5 (Android): a thread for what a DMA kick to VIF1 or GIF starts: VIF1 unpacks, VU1 microprograms, XGKICKs and the
// writes to the ring of PCSX2's GS. In a fight this was 60% of the game thread, and it is parallel on the PS2 as well.
//
// The game sees the DMA finish at once, as before: the chain was already copied at the kick, so nothing here reads guest memory.
// What the worker owns (VU1 memory, vif1_regs, the PATH3 mask) the game thread reaches only after sync(): PS2Memory calls it when
// the game touches those registers or that memory. A vsync goes through the queue, so the stream keeps its order, and the game
// may be only one frame ahead of the worker.
#include "runtime/hl_vu_worker.h"
#include "runtime/hl_perf.h"
#include "runtime/ps2_memory.h"

#include <condition_variable>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <deque>
#include <exception>
#include <mutex>
#include <thread>
#if defined(__linux__)
#include <sys/prctl.h>
#endif

namespace hl_vuworker
{
    namespace
    {
        struct Command
        {
            Kind kind = Kind::Call;
            bool frameEnd = false;
            PS2Memory *memory = nullptr;
            Bytes data;
            std::function<void()> call;
        };

        constexpr uint64_t kMaxQueuedBytes = 48ull << 20;
        // How many vsyncs of work the game can be ahead of the worker: it works in bursts of 2 vsyncs, and each side keeps
        // up over the pair even when one runs late inside it
        constexpr uint32_t kMaxFramesAhead = 1u;

        std::mutex s_mutex;
        std::condition_variable s_wakeWorker, s_wakeGame;
        std::deque<Command> s_queue;
        std::vector<Bytes> s_free;
        uint64_t s_queuedBytes = 0;
        uint32_t s_framesQueued = 0;
        bool s_running = false; // running a command
        bool s_workerAsleep = false;
        bool s_gameWaiting = false;
        thread_local bool t_worker = false;

        void execute(Command &command)
        {
            try
            {
                switch (command.kind)
                {
                case Kind::Vif1:
                    command.memory->processVIF1Data(command.data.data(), static_cast<uint32_t>(command.data.size()));
                    break;
                case Kind::Gif:
                    command.memory->submitGifPacket(GifPathId::Path3, command.data.data(), static_cast<uint32_t>(command.data.size()), true);
                    break;
                case Kind::Call:
                    command.call();
                    break;
                }
            }
            catch (const std::exception &e)
            {
                std::fprintf(stderr, "[vuworker] %s\n", e.what());
            }
        }

        void workerMain()
        {
            t_worker = true;
#if defined(__linux__)
            prctl(PR_SET_NAME, "VuWorker", 0, 0, 0);
#endif
            std::unique_lock lock(s_mutex);
            for (;;)
            {
                if (s_queue.empty())
                {
                    s_running = false;
                    if (s_gameWaiting)
                        s_wakeGame.notify_all();
                    // a moment awake: a kick usually follows, and waking this thread is the game thread's cost
                    lock.unlock();
                    for (int i = 0; i < 2000; ++i)
                    {
#if defined(__aarch64__)
                        __asm__ volatile("isb");
#endif
                    }
                    lock.lock();
                    if (s_queue.empty())
                    {
                        s_workerAsleep = true;
                        s_wakeWorker.wait(lock, [] { return !s_queue.empty(); });
                        s_workerAsleep = false;
                    }
                }
                Command command = std::move(s_queue.front());
                s_queue.pop_front();
                s_running = true;
                lock.unlock();

                execute(command);

                lock.lock();
                s_queuedBytes -= command.data.size();
                if (command.frameEnd)
                    --s_framesQueued;
                // NSUN5: up to 256 kept (a fight frame posts hundreds of transfers: with 16 the game thread
                // allocated and freed a vector for most of them), none over 4 MB
                // (up to 16 MB each: a fight chain is 2-4.5 MB and was freed and mapped again every frame; the size is
                // kept, the chain walk writes over it without zeroing)
                if (command.data.capacity() != 0u && command.data.capacity() <= (16u << 20))
                {
                    if (s_free.size() < 256u)
                        s_free.push_back(std::move(command.data));
                    else
                    {   // full: it takes the smallest one's place when larger
                        size_t small = 0;
                        for (size_t i = 1; i < s_free.size(); ++i)
                            if (s_free[i].capacity() < s_free[small].capacity())
                                small = i;
                        if (s_free[small].capacity() < command.data.capacity())
                            s_free[small] = std::move(command.data);
                    }
                }
                if (s_gameWaiting)
                    s_wakeGame.notify_all();
            }
        }

        void start()
        {
            static std::once_flag once;
            std::call_once(once, [] { std::thread(workerMain).detach(); });
        }

        void push(Command &&command)
        {
            start();
            std::unique_lock lock(s_mutex);
            if (s_queuedBytes > kMaxQueuedBytes || (command.frameEnd && s_framesQueued >= kMaxFramesAhead))
            {   // (the game is too far ahead of the worker)
                hl_perf::Scope wait(hl_perf::kWaitVu);
                s_gameWaiting = true;
                const bool frameEnd = command.frameEnd;
                s_wakeGame.wait(lock, [frameEnd] { return s_queuedBytes <= kMaxQueuedBytes && (!frameEnd || s_framesQueued < kMaxFramesAhead); });
                s_gameWaiting = false;
            }
            s_queuedBytes += command.data.size();
            if (command.frameEnd)
                ++s_framesQueued;
            s_queue.push_back(std::move(command));
            if (s_workerAsleep)
                s_wakeWorker.notify_one();
        }
    }

    bool enabled()
    {
        static const bool on = []
        {
            const char *v = std::getenv("HL_VUWORKER");
            return !(v && std::strcmp(v, "0") == 0);
        }();
        return on;
    }

    bool onWorker() { return t_worker; }

    void post(PS2Memory *memory, Kind kind, Bytes &&data)
    {
        Command command;
        command.kind = kind;
        command.memory = memory;
        command.data = std::move(data);
        push(std::move(command));
    }

    void postCall(std::function<void()> call, bool frameEnd)
    {
        Command command;
        command.kind = Kind::Call;
        command.frameEnd = frameEnd;
        command.call = std::move(call);
        push(std::move(command));
    }

    void sync()
    {
        if (t_worker || !enabled())
            return;
        std::unique_lock lock(s_mutex);
        if (s_queue.empty() && !s_running)
            return;
        hl_perf::Scope wait(hl_perf::kWaitVu);
        s_gameWaiting = true;
        s_wakeGame.wait(lock, [] { return s_queue.empty() && !s_running; });
        s_gameWaiting = false;
    }

    bool busy()
    {
        if (t_worker || !enabled())
            return false;
        std::lock_guard lock(s_mutex);
        return !s_queue.empty() || s_running;
    }

    Bytes takeBuffer()
    {
        std::lock_guard lock(s_mutex);
        if (s_free.empty())
            return {};
        // the largest kept (the small transfers' buffers are kept too: a chain started in one of them grew it every time)
        size_t best = 0;
        for (size_t i = 1; i < s_free.size(); ++i)
            if (s_free[i].capacity() > s_free[best].capacity())
                best = i;
        Bytes buffer = std::move(s_free[best]);
        s_free[best] = std::move(s_free.back());
        s_free.pop_back();
        return buffer;
    }
}
