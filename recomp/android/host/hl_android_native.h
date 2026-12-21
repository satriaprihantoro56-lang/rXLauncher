// hl_android_native.h — Android-native platform layer that replaces SDL3 in libun5.so (CMake: -DHL_NO_SDL3=ON).
//
// What SDL3 did for the engine, and what takes its place:
//   SDL_CreateWindow / window pointer   -> Surface of the GameSurfaceView (Kotlin), handed over by JNI: State::window()
//   SDL_PumpEvents / SDL_PollEvent      -> State::pollEvent() (lifecycle and surface events queued from the UI thread)
//   WILL_ENTER_BACKGROUND handshake     -> State::surfaceLost() blocks the UI thread until the engine let go of the surface
//   SDL_GetTicks / SDL_Delay            -> ticksMs() / delayMs()
//   SDL_ShowSimpleMessageBox            -> showError() (log + NativePlatformBridge.showFatal on the UI thread)
//   SDL_Gamepad                         -> none here: GameActivity reads the controller (PadTranslator) and TouchBridge
//                                          delivers it with the touch pad (nativeSetPad), the same path as a custom map
//   SDL audio                           -> AAudio (native/audio/aaudio_backend.cpp)
//
// The header has no Android includes, so the state machine is tested on the PC (tests/test_android_native.cpp).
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
        Quit,       // the activity is finishing
        Background, // the surface goes (onPause or surfaceDestroyed): stop presenting, then State::ackSurfaceLost()
        Foreground, // the app is back (onResume): look for the surface again
        Resize      // a surface (new or of another size) came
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

    // Defined in hl_android_native.cpp (Android: log + a dialog; elsewhere: stderr).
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

        // The window of the Surface and its size in pixels; release frees a reference taken for a window (ANativeWindow_release).
        // A new window replaces the old one (the old reference is released after the swap).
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
            // (each call got its own reference, even for the same underlying window: the old one is given back)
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

        // The window, waiting up to timeoutMs for the surface to come. nullptr when it never did.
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

        // The engine says whether the GS holds the window now (gsxSurfaceChanged / gsxSurfaceDestroyed).
        void setSurfaceInUse(bool inUse)
        {
            std::lock_guard<std::mutex> lk(m_mtx);
            m_inUse = inUse;
        }

        // UI thread, from surfaceDestroyed: Android wants the surface untouched once this returns. If the GS holds it, queue a
        // Background event and wait (up to timeoutMs) for the engine's ackSurfaceLost(); then the window is let go.
        // Returns false when the engine did not answer in time.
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

        // Engine thread, after it stopped presenting into the surface.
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
} // namespace hl::native_platform
