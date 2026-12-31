#pragma once
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstdint>
#include <cstdio>
#include <ctime>
#include <deque>
#include <mutex>
#include <unistd.h>

namespace hl::native_platform
{
    enum class EventType : uint8_t
    {
        None = 0,
        Quit,
        Background,
        Foreground,
        Resize
    };

    struct Event
    {
        EventType type = EventType::None;
        int width = 0;
        int height = 0;
    };

    inline uint64_t ticksMs()
    {
        struct timespec ts{};
        clock_gettime(CLOCK_MONOTONIC, &ts);
        return static_cast<uint64_t>(ts.tv_sec) * 1000ull + static_cast<uint64_t>(ts.tv_nsec) / 1000000ull;
    }

    inline void delayMs(uint32_t ms)
    {
        if (ms > 0)
            usleep(ms * 1000u);
    }

    void showError(const char *message);

    class State
    {
    public:
        using ReleaseFn = void (*)(void *);

        static State &instance()
        {
            static State s;
            return s;
        }

        void setWindow(void *nativeWindow, int width, int height, ReleaseFn release)
        {
            void *old = nullptr;
            ReleaseFn oldRelease = nullptr;
            {
                std::lock_guard<std::mutex> lk(m_mtx);
                old = m_window;
                oldRelease = m_release;
                m_window = nativeWindow;
                m_release = release;
                m_width = width;
                m_height = height;
                if (nativeWindow)
                    m_events.push_back({EventType::Resize, width, height});
            }
            m_cv.notify_all();
            if (old && oldRelease)
                oldRelease(old);
        }

        void *window(int *pw, int *ph) const
        {
            std::lock_guard<std::mutex> lk(m_mtx);
            if (pw)
                *pw = m_width;
            if (ph)
                *ph = m_height;
            return m_window;
        }

        void *waitForWindow(uint32_t timeoutMs, int *pw, int *ph)
        {
            std::unique_lock<std::mutex> lk(m_mtx);
            m_cv.wait_for(lk, std::chrono::milliseconds(timeoutMs), [&] { return m_window != nullptr; });
            if (pw)
                *pw = m_width;
            if (ph)
                *ph = m_height;
            return m_window;
        }

        void pushEvent(EventType type, int w = 0, int h = 0)
        {
            {
                std::lock_guard<std::mutex> lk(m_mtx);
                m_events.push_back({type, w, h});
            }
            m_cv.notify_all();
        }

        bool pollEvent(Event &out)
        {
            std::lock_guard<std::mutex> lk(m_mtx);
            if (m_events.empty())
                return false;
            out = m_events.front();
            m_events.pop_front();
            return true;
        }

        void setSurfaceInUse(bool inUse)
        {
            std::lock_guard<std::mutex> lk(m_mtx);
            m_inUse = inUse;
        }

        bool surfaceLost(uint32_t timeoutMs)
        {
            std::unique_lock<std::mutex> lk(m_mtx);
            bool acked = true;
            if (m_inUse)
            {
                m_ackPending = true;
                m_events.push_back({EventType::Background, 0, 0});
                m_cv.notify_all();
                acked = m_cv.wait_for(lk, std::chrono::milliseconds(timeoutMs), [&] { return !m_ackPending; });
                m_ackPending = false;
            }
            void *old = m_window;
            ReleaseFn release = m_release;
            m_window = nullptr;
            m_release = nullptr;
            m_width = m_height = 0;
            lk.unlock();
            if (old && release)
                release(old);
            return acked;
        }

        void ackSurfaceLost()
        {
            {
                std::lock_guard<std::mutex> lk(m_mtx);
                m_inUse = false;
                m_ackPending = false;
            }
            m_cv.notify_all();
        }

    private:
        mutable std::mutex m_mtx;
        std::condition_variable m_cv;
        void *m_window = nullptr;
        ReleaseFn m_release = nullptr;
        int m_width = 0, m_height = 0;
        std::deque<Event> m_events;
        bool m_inUse = false;
        bool m_ackPending = false;
    };
}
