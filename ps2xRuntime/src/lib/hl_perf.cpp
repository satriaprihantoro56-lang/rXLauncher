// NSUN5: the per-frame numbers of HL_PERF=1 (see runtime/hl_perf.h). Every second a line in the log and on the overlay.
// HL_PERF_FROM=<vsync>: the fixed measure: from that vsync 10 s of warm-up, then 30 s measured, then a [perf] RESULT line.
#include <sys/resource.h>
#include <cerrno>
#include "runtime/hl_perf.h"

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdio>
#include <sched.h>
#include <algorithm>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>
#if defined(__linux__)
#include <dirent.h>
#endif

namespace hl_perf
{
    bool g_on = false;

    namespace
    {
#if defined(__aarch64__)
        // (the game thread known by its thread pointer: a thread_local here went through the dynamic TLS resolver of a
        // dlopen'ed library at every call, and the VU worker calls in at every packet only to be told no: 2.4% of its
        // time on the Mi A3, 2026-11-13)
        const void *s_gameTp = nullptr;
        inline bool onGame() { return __builtin_thread_pointer() == s_gameTp; }
        inline void markGame() { s_gameTp = __builtin_thread_pointer(); }
#else
        thread_local bool t_game = false;
        inline bool onGame() { return t_game; }
        inline void markGame() { t_game = true; }
#endif
        Cat s_current = kEe;
        uint64_t s_last = 0;
        uint64_t s_ticks[kCount] = {};
        std::atomic<uint64_t> s_bytes{0};

        inline uint64_t now()
        {
#if defined(__aarch64__)
            uint64_t v;
            __asm__ volatile("mrs %0, cntvct_el0" : "=r"(v));
            return v;
#else
            return static_cast<uint64_t>(std::chrono::steady_clock::now().time_since_epoch().count());
#endif
        }

        double ticksPerMs()
        {
#if defined(__aarch64__)
            uint64_t f;
            __asm__ volatile("mrs %0, cntfrq_el0" : "=r"(f));
            return static_cast<double>(f) / 1000.0;
#else
            return static_cast<double>(std::chrono::steady_clock::period::den) / std::chrono::steady_clock::period::num / 1000.0;
#endif
        }

        struct Window
        {
            uint64_t startTick = 0;
            uint64_t ticks[kCount] = {};
            uint64_t gsNs = 0, replayNs = 0;
            uint64_t vuNs = 0;
            uint64_t iopNs = 0;
            uint64_t bytes = 0;
            uint32_t frames = 0;
            std::vector<float> frameMs;
        };

        // The heavy threads at nice -10 (HL_NICE=<n> for another; 0 to leave them). On the Retroid limited to sd480p, with
        // 3 of them on 2 big cores: pairs of vsyncs over 44 ms 22.2% -> 14.5%. (GS only exists after the game starts.)
        void applyNice()
        {
#if defined(__linux__)
            static const char *const env = std::getenv("HL_NICE");
            static const char *const value = env ? env : "-10";
            static uint32_t s_done = 0;
            static const uint32_t wanted = std::getenv("HL_IOP_THREAD") && std::getenv("HL_IOP_THREAD")[0] == '1' ? 4u : 3u;
            if (s_done >= wanted)
                return;
            DIR *dir = opendir("/proc/self/task");
            if (!dir)
                return;
            uint32_t done = 0;
            while (dirent *entry = readdir(dir))
            {
                if (entry->d_name[0] == '.')
                    continue;
                char path[96], comm[32] = {};
                std::snprintf(path, sizeof(path), "/proc/self/task/%s/comm", entry->d_name);
                FILE *f = std::fopen(path, "r");
                if (!f)
                    continue;
                const bool ok = std::fgets(comm, sizeof(comm), f) != nullptr;
                std::fclose(f);
                if (ok && (std::strcmp(comm, "GameThread\n") == 0 || std::strcmp(comm, "VuWorker\n") == 0 || std::strcmp(comm, "GS\n") == 0 || std::strcmp(comm, "IopWorker\n") == 0))
                {
                    const int r = setpriority(PRIO_PROCESS, static_cast<id_t>(std::atoi(entry->d_name)), std::atoi(value));
                    std::fprintf(stderr, "[perf] nice %s tid %s: %d (errno %d)\n", comm, entry->d_name, r, r ? errno : 0);
                    // HL_PIN=0 turns this off: the EE and the VU1 on the big cores only (the scheduler otherwise moves them to small ones as soon as there is room)
                    const char *pin = std::getenv("HL_PIN");
                    // HL_PIN=x: one big core each, from the last: the EE, the VU1, PCSX2's GS (three threads that each fill a
                    // core in a fight; with the set of big cores the scheduler put two on one, Mi A3 2026-11-12)
                    if (pin && pin[0] == 'x')
                    {
                        int capacity[32] = {}, count = 0, lowest = 1 << 30;
                        for (; count < 32; ++count)
                        {
                            char cap[96];
                            std::snprintf(cap, sizeof(cap), "/sys/devices/system/cpu/cpu%d/cpu_capacity", count);
                            FILE *c = std::fopen(cap, "r");
                            if (!c || std::fscanf(c, "%d", &capacity[count]) != 1)
                            {
                                if (c)
                                    std::fclose(c);
                                break;
                            }
                            std::fclose(c);
                            lowest = std::min(lowest, capacity[count]);
                        }
                        int big[32], nbig = 0;
                        for (int i = count - 1; i >= 0; --i)
                            if (capacity[i] > lowest)
                                big[nbig++] = i;
                        const int slot = std::strcmp(comm, "GameThread\n") == 0 ? 0 : std::strcmp(comm, "VuWorker\n") == 0 ? 1 : std::strcmp(comm, "GS\n") == 0 ? 2 : 3;
                        if (nbig > slot)
                        {
                            cpu_set_t one;
                            CPU_ZERO(&one);
                            CPU_SET(big[slot], &one);
                            const int a = sched_setaffinity(static_cast<pid_t>(std::atoi(entry->d_name)), sizeof(one), &one);
                            std::fprintf(stderr, "[perf] pin %s alone to cpu%d: %d\n", comm, big[slot], a);
                            ++done;
                            continue;
                        }
                    }
                    if (!(pin && pin[0] == '0') && (std::strcmp(comm, "GameThread\n") == 0 || std::strcmp(comm, "VuWorker\n") == 0 || std::strcmp(comm, "IopWorker\n") == 0 || std::strcmp(comm, "GS\n") == 0))
                    {
                        cpu_set_t set;
                        CPU_ZERO(&set);
                        int lowest = 1 << 30, highest = 0, capacity[32] = {};
                        int count = 0;
                        for (; count < 32; ++count)
                        {
                            char cap[96];
                            std::snprintf(cap, sizeof(cap), "/sys/devices/system/cpu/cpu%d/cpu_capacity", count);
                            FILE *c = std::fopen(cap, "r");
                            if (!c || std::fscanf(c, "%d", &capacity[count]) != 1)
                            {
                                if (c)
                                    std::fclose(c);
                                break;
                            }
                            std::fclose(c);
                            lowest = std::min(lowest, capacity[count]);
                            highest = std::max(highest, capacity[count]);
                        }
                        // the fast cores by what they may run at now, not by their capacity alone: capacity x the frequency the
                        // policy allows (its lowest under powersave), the ones at 60% of the best or more. On the RG Cube with a
                        // battery profile the prime A76 is on powersave at 614 MHz: the game thread landed on it (2026-11-12).
                        double speed[32] = {}, best = 0.0;
                        for (int i = 0; i < count; ++i)
                        {
                            const auto readLong = [](const char *fmt, int cpu) -> double
                            {
                                char path[128];
                                std::snprintf(path, sizeof(path), fmt, cpu);
                                FILE *f = std::fopen(path, "r");
                                long v = 0;
                                if (f)
                                {
                                    if (std::fscanf(f, "%ld", &v) != 1)
                                        v = 0;
                                    std::fclose(f);
                                }
                                return static_cast<double>(v);
                            };
                            double top = readLong("/sys/devices/system/cpu/cpu%d/cpufreq/cpuinfo_max_freq", i);
                            double allowed = readLong("/sys/devices/system/cpu/cpu%d/cpufreq/scaling_max_freq", i);
                            char gpath[128], gov[32] = {};
                            std::snprintf(gpath, sizeof(gpath), "/sys/devices/system/cpu/cpu%d/cpufreq/scaling_governor", i);
                            if (FILE *g = std::fopen(gpath, "r"))
                            {
                                if (!std::fgets(gov, sizeof(gov), g))
                                    gov[0] = 0;
                                std::fclose(g);
                            }
                            if (std::strncmp(gov, "powersave", 9) == 0)
                                allowed = readLong("/sys/devices/system/cpu/cpu%d/cpufreq/scaling_min_freq", i);
                            speed[i] = top > 0.0 && allowed > 0.0 ? capacity[i] * std::min(allowed / top, 1.0) : capacity[i];
                            best = std::max(best, speed[i]);
                        }
                        for (int i = 0; i < count; ++i)
                            if (capacity[i] > lowest && speed[i] >= 0.6 * best)
                                CPU_SET(i, &set);
                        // PCSX2's GS on the fast cores too when there are three or more (the EE, the VU1 and the GS each fill
                        // one in a fight); with three, the IOP (a quarter of a core, and it runs ahead) goes to the others.
                        // RG Cube, battery profile, 2x: the GS left free landed on the A55s at 24-30 ms a frame (2026-11-12).
                        // HL_PIN_GS=0/1 and HL_PIN_IOP=fast/rest override.
                        const int nfast = CPU_COUNT(&set);
                        const char *pinGs = std::getenv("HL_PIN_GS");
                        const char *pinIop = std::getenv("HL_PIN_IOP");
                        if (std::strcmp(comm, "GS\n") == 0 && !(pinGs ? pinGs[0] == '1' : nfast >= 3))
                            CPU_ZERO(&set);
                        if (std::strcmp(comm, "IopWorker\n") == 0 && (pinIop ? pinIop[0] == 'r' : nfast >= 2))
                        {
                            cpu_set_t rest;
                            CPU_ZERO(&rest);
                            for (int i = 0; i < count; ++i)
                                if (!CPU_ISSET(i, &set))
                                    CPU_SET(i, &rest);
                            if (CPU_COUNT(&rest) > 0)
                                set = rest;
                        }
                        if (CPU_COUNT(&set) > 0)
                        {
                            const int a = sched_setaffinity(static_cast<pid_t>(std::atoi(entry->d_name)), sizeof(set), &set);
                            char list[96] = {};
                            for (int i = 0, n = 0; i < count && n < 90; ++i)
                                if (CPU_ISSET(i, &set))
                                    n += std::snprintf(list + n, sizeof(list) - n, "%s%d", n ? "," : "", i);
                            static char lastLog[4][128] = {};
                            const int tidx = std::strcmp(comm, "GameThread\n") == 0 ? 0 : std::strcmp(comm, "VuWorker\n") == 0 ? 1 : std::strcmp(comm, "IopWorker\n") == 0 ? 2 : 3;
                            if (std::strcmp(lastLog[tidx], list) != 0)
                            {
                                std::snprintf(lastLog[tidx], sizeof(lastLog[tidx]), "%s", list);
                                std::fprintf(stderr, "[perf] pin %.*s to cpu %s: %d\n", static_cast<int>(std::strlen(comm)) - 1, comm, list, a);
                            }
                        }
                    }
                    ++done;
                }
            }
            closedir(dir);
            s_done = done;
#endif
        }

        // CPU time of threads by name (comm with its newline)
        template <size_t N>
        uint64_t threadsNs(const char *const (&names)[N])
        {
            uint64_t total = 0;
#if defined(__linux__)
            DIR *dir = opendir("/proc/self/task");
            if (!dir)
                return 0;
            while (dirent *entry = readdir(dir))
            {
                if (entry->d_name[0] == '.')
                    continue;
                char path[96], comm[32] = {};
                std::snprintf(path, sizeof(path), "/proc/self/task/%s/comm", entry->d_name);
                FILE *f = std::fopen(path, "r");
                if (!f)
                    continue;
                const bool ok = std::fgets(comm, sizeof(comm), f) != nullptr;
                std::fclose(f);
                bool match = false;
                for (const char *name : names)
                    match = match || std::strcmp(comm, name) == 0;
                if (!ok || !match)
                    continue;
                std::snprintf(path, sizeof(path), "/proc/self/task/%s/schedstat", entry->d_name);
                f = std::fopen(path, "r");
                if (!f)
                    continue;
                unsigned long long ns = 0;
                if (std::fscanf(f, "%llu", &ns) == 1)
                    total += ns;
                std::fclose(f);
            }
            closedir(dir);
#endif
            return total;
        }
        // PCSX2's GS threads ("GS", and "CPU Thread" that feeds it)
        uint64_t gsThreadsNs()
        {
            static const char *const names[] = {"GS\n", "CPU Thread\n"};
            return threadsNs(names);
        }
        // of those, the replay thread alone: it feeds the GS and holds hl_native's parser, and it can live on a small core
        uint64_t replayThreadNs()
        {
            static const char *const names[] = {"CPU Thread\n"};
            return threadsNs(names);
        }
        // HL_IOP_THREAD=1: the IOP's own thread
        uint64_t iopThreadNs()
        {
            static const char *const names[] = {"IopWorker\n"};
            return threadsNs(names);
        }
        // hl_vu_worker: VIF1, VU1, the GIF and the ring, when they are not on the game thread
        uint64_t vuThreadNs()
        {
            static const char *const names[] = {"VuWorker\n"};
            return threadsNs(names);
        }

        std::mutex s_lineMutex;
        std::string s_line;
        bool s_quiet = false;
        float s_worstFrameMs = 0.0f;

        Window s_second, s_measure;
        uint64_t s_gsLast = 0;
        uint64_t s_lastVsync = 0, s_secondStart = 0, s_measureStart = 0;
        enum class Phase { Off, Waiting, Warm, Measuring, Done } s_phase = Phase::Off;
        uint32_t s_from = 0;

        void accumulate(Window &w, const uint64_t *deltaTicks, uint64_t gsNs, uint64_t vuNs, uint64_t replayNs, uint64_t bytes)
        {
            for (int i = 0; i < kCount; ++i)
                w.ticks[i] += deltaTicks[i];
            w.gsNs += gsNs;
            w.vuNs += vuNs;
            w.replayNs += replayNs;
            w.bytes += bytes;
        }

        std::string describe(const Window &w, double fps, double tpm)
        {
            const double frames = std::max<uint32_t>(w.frames, 1u);
            const auto ms = [&](Cat c) { return static_cast<double>(w.ticks[c]) / tpm / frames; };
            char text[320];
            std::snprintf(text, sizeof(text), "%.1f fps | EE %.1f VU0 %.1f VU1 %.1f GS %.1f IOP %.1f parse %.1f ring %.1f waitGS %.1f waitVU %.1f idle %.1f ms | replay %.1f | %.2f MB/f | iopw %.1f",
                          fps, ms(kEe), ms(kVu0), ms(kVu1) + static_cast<double>(w.vuNs) / 1e6 / frames, static_cast<double>(w.gsNs) / 1e6 / frames, ms(kIop), ms(kGifParse), ms(kRing), ms(kWaitGs), ms(kWaitVu), ms(kIdle),
                          static_cast<double>(w.replayNs) / 1e6 / frames, static_cast<double>(w.bytes) / 1048576.0 / frames, static_cast<double>(w.iopNs) / 1e6 / frames);
            return text;
        }
    }

    static std::atomic<uint64_t> s_workerWaitGs{0};
    void addWaitGs(uint64_t ticks) { s_workerWaitGs.fetch_add(ticks, std::memory_order_relaxed); }
    uint64_t ticksNow() { return now(); }

    Cat switchTo(Cat next)
    {
        if (!onGame())
            return next;
        const uint64_t t = now();
        s_ticks[s_current] += t - s_last;
        s_last = t;
        const Cat previous = s_current;
        s_current = next;
        return previous;
    }

    void backToEe()
    {
        if (g_on && s_current != kEe)
            switchTo(kEe);
    }

    void startOnGameThread()
    {
        // (HL_METER: the in-game counter, without the log's lines)
        if (!std::getenv("HL_PERF") && !std::getenv("HL_METER"))
            return;
        s_quiet = !std::getenv("HL_PERF");
        markGame();
        s_last = s_secondStart = s_lastVsync = now();
        if (const char *from = std::getenv("HL_PERF_FROM"))
        {
            s_from = static_cast<uint32_t>(std::atoi(from));
            s_phase = Phase::Waiting;
        }
        g_on = true;
    }

    void addStreamBytes(uint64_t bytes)
    {
        if (g_on)
            s_bytes.fetch_add(bytes, std::memory_order_relaxed);
    }

    void onVsync(uint32_t tick)
    {
        if ((tick & 63u) == 0u)
            applyNice();
        if (!g_on || !onGame())
            return;
        static const double tpm = ticksPerMs();
        const Cat here = switchTo(s_current); // (brings the counters up to now)
        (void)here;
        const uint64_t t = s_last;
        const float frameMs = static_cast<float>(static_cast<double>(t - s_lastVsync) / tpm);
        s_lastVsync = t;
        ++s_second.frames;
        s_worstFrameMs = std::max(s_worstFrameMs, frameMs);

        if (s_phase == Phase::Waiting && tick >= s_from)
        {
            s_phase = Phase::Warm;
            s_measureStart = t;
            std::fprintf(stderr, "[perf] vsync %u: 10 s of warm-up\n", tick);
        }
        else if (s_phase == Phase::Warm && static_cast<double>(t - s_measureStart) / tpm >= 10000.0)
        {
            s_phase = Phase::Measuring;
            s_measureStart = t;
            s_measure = {};
            std::fprintf(stderr, "[perf] vsync %u: measuring 30 s\n", tick);
        }
        if (s_phase == Phase::Measuring)
        {
            ++s_measure.frames;
            s_measure.frameMs.push_back(frameMs);
        }
        // HL_PERF_SLOW=<ms>: every frame over that, with where it went (in the measure only)
        {
            static const float s_slow = []
            {
                const char *v = std::getenv("HL_PERF_SLOW");
                return v ? static_cast<float>(std::atof(v)) : 0.0f;
            }();
            static uint64_t s_at[kCount] = {};
            if (s_slow > 0.0f)
            {
                if (s_phase == Phase::Measuring && frameMs > s_slow)
                {
                    const auto ms = [&](Cat c) { return static_cast<double>(s_ticks[c] - s_at[c]) / tpm; };
                    std::fprintf(stderr, "[slow] v%u %.1f ms: EE %.1f VU0 %.1f IOP %.1f waitVU %.1f idle %.1f\n", tick, frameMs, ms(kEe), ms(kVu0), ms(kIop), ms(kWaitVu), ms(kIdle));
                }
                std::memcpy(s_at, s_ticks, sizeof(s_at));
            }
        }

        if (static_cast<double>(t - s_secondStart) / tpm < 1000.0)
            return;

        // a second is up: everything since the last one
        static uint64_t s_prev[kCount] = {};
        uint64_t delta[kCount];
        for (int i = 0; i < kCount; ++i)
        {
            delta[i] = s_ticks[i] - s_prev[i];
            s_prev[i] = s_ticks[i];
        }
        delta[kWaitGs] += s_workerWaitGs.exchange(0, std::memory_order_relaxed);
        const uint64_t gsNow = gsThreadsNs();
        const uint64_t gsDelta = gsNow - s_gsLast;
        s_gsLast = gsNow;
        static uint64_t s_vuLast = 0;
        const uint64_t vuNow = vuThreadNs();
        const uint64_t vuDelta = vuNow - s_vuLast;
        s_vuLast = vuNow;
        const uint64_t bytes = s_bytes.exchange(0, std::memory_order_relaxed);
        static uint64_t s_replayLast = 0;
        const uint64_t replayNow = replayThreadNs();
        const uint64_t replayDelta = replayNow - s_replayLast;
        s_replayLast = replayNow;
        accumulate(s_second, delta, gsDelta, vuDelta, replayDelta, bytes);
        if (s_phase == Phase::Measuring)
            accumulate(s_measure, delta, gsDelta, vuDelta, replayDelta, bytes);
        {
            static uint64_t s_iopLast = 0;
            const uint64_t iopNow = iopThreadNs();
            s_second.iopNs += iopNow - s_iopLast;
            if (s_phase == Phase::Measuring)
                s_measure.iopNs += iopNow - s_iopLast;
            s_iopLast = iopNow;
        }

        const double fps = s_second.frames * 1000.0 / (static_cast<double>(t - s_secondStart) / tpm);
        const std::string text = describe(s_second, fps, tpm);
        {
            std::lock_guard<std::mutex> lock(s_lineMutex);
            char worst[32];
            std::snprintf(worst, sizeof(worst), " | worst %.1f ms", static_cast<double>(s_worstFrameMs));
            s_line = text + worst;
        }
        s_worstFrameMs = 0.0f;
        if (!s_quiet)
            std::fprintf(stderr, "[perf] v%u %s\n", tick, text.c_str());
        s_second = {};
        s_secondStart = t;

        if (s_phase == Phase::Measuring && static_cast<double>(t - s_measureStart) / tpm >= 30000.0)
        {
            s_phase = Phase::Done;
            const double seconds = static_cast<double>(t - s_measureStart) / tpm / 1000.0;
            std::vector<float> sorted = s_measure.frameMs;
            std::sort(sorted.begin(), sorted.end(), [](float a, float b) { return a > b; });
            const size_t worst = std::max<size_t>(1u, sorted.size() / 100u);
            double sum = 0.0;
            for (size_t i = 0; i < worst && i < sorted.size(); ++i)
                sum += sorted[i];
            const double low = sum > 0.0 ? 1000.0 / (sum / static_cast<double>(worst)) : 0.0;
            const std::string result = describe(s_measure, s_measure.frames / seconds, tpm);
            std::fprintf(stderr, "[perf] RESULT low1 %.1f fps, %u frames in %.1f s: %s\n", low, s_measure.frames, seconds, result.c_str());
            // The game works in cycles of 2 vsyncs (25 frames per second): what the player sees is the time of a pair
            std::vector<float> pairs;
            for (size_t i = 1; i < s_measure.frameMs.size(); i += 2)
                pairs.push_back(s_measure.frameMs[i - 1] + s_measure.frameMs[i]);
            std::sort(pairs.begin(), pairs.end(), [](float a, float b) { return a > b; });
            size_t over = 0u;
            for (const float p : pairs)
                over += p > 44.0f ? 1u : 0u;
            if (!pairs.empty())
                std::fprintf(stderr, "[perf] PAIRS %zu of 2 vsyncs: %.1f%% over 44 ms, median %.1f ms, 1%% worst %.1f ms, worst %.1f ms\n", pairs.size(),
                             100.0 * static_cast<double>(over) / static_cast<double>(pairs.size()), pairs[pairs.size() / 2u], pairs[pairs.size() / 100u], pairs[0]);
        }
    }

    const char *line()
    {
        static std::string copy;
        std::lock_guard<std::mutex> lock(s_lineMutex);
        copy = s_line;
        return copy.c_str();
    }
}
