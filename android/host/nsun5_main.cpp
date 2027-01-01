#include "hl_game.h"
#if defined(HL_USE_NATIVE_SEAMS)
#include <sched.h>
#include <sys/resource.h>
#include <memory>
#include "audio/audio.h"
#include "gfx/gfx.h"
#include "vu1/vu1.h"
#endif
#include "hl_host_pad.h"
#include "online/hl_online.h"
#include "ps2_live_ring.h"
#include "runtime/gs/hl_gs_live.h"
#include "runtime/hl_perf.h"

#if defined(HL_NO_SDL3)
#include "hl_android_native.h"
#define HL_TICKS() hl::native_platform::ticksMs()
#else
#include <SDL3/SDL.h>
#include <SDL3/SDL_main.h>
#define HL_TICKS() SDL_GetTicks()
#endif
#include <android/log.h>
#include <dlfcn.h>
#include <jni.h>
#include <pthread.h>
#include <signal.h>
#include <sys/stat.h>
#include <sys/system_properties.h>
#include <ucontext.h>
#include <unistd.h>

#include <atomic>
#include <cerrno>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <thread>
#include <ctime>
#if defined(HL_PGO_RECORD)
extern "C" void __llvm_profile_set_filename(const char *);
extern "C" int __llvm_profile_write_file(void);
#endif

int ps2x_runtime_main(int argc, char *argv[]);
#if defined(HL_WATCH_BUILD)
namespace hl_watch
{
    void setup();
}
#endif
namespace hl_nominum_vu1
{
    void setup();
}
void hlProfStart();
void hl_spu2_install();
void hl_spu2_pause(bool paused);

#if defined(HL_JP)
#define HL_ELF "SLPS_258.37"
#define HL_LIB "/libnsac2port.so"
#else
#define HL_ELF "SLES_556.05"
#define HL_LIB "/libnsun5port.so"
#endif

namespace
{
    // Indonesian labels of the program file: writes a copy of the base's ELF with these strings changed.
    // False (and no copy used) unless every original byte matches.
    bool writeIndoElf(const std::string &base, const std::string &out)
    {
        struct Change { size_t at, len; const char *from, *to; };
        static const Change changes[] = {
        {0x513e4c, 18, "\116\157\000\000\131\145\163\000\000\000\000\000\103\141\156\143\145\154",
         "\107\141\153\000\131\141\000\000\000\000\000\000\102\141\164\141\154\000"},
        {0x5142b0, 37, "\123\164\141\171\000\000\000\000\106\157\154\154\157\167\000\000\122\145\164\165\162\156\000\000\124\151\155\145\000\000\000\000\111\164\145\155\163",
         "\124\165\156\147\147\165\000\000\111\153\165\164\000\000\000\000\113\145\155\142\141\154\151\000\127\141\153\164\165\000\000\000\111\164\145\155\000"},
        {0x514328, 13, "\122\145\167\141\162\144\000\000\115\157\156\145\171",
         "\110\141\144\151\141\150\000\000\125\141\156\147\000"},
        {0x514348, 30, "\121\165\151\164\077\000\000\000\116\145\170\164\000\000\000\000\102\141\143\153\000\000\000\000\123\141\166\145\000\000",
         "\113\145\154\165\141\162\077\000\114\141\156\152\165\164\000\000\113\145\155\142\141\154\151\000\123\151\155\160\141\156"},
        {0x514371, 10, "\165\171\000\000\000\000\000\123\145\154",
         "\145\154\151\000\000\000\000\112\165\141"},
        {0x514388, 22, "\103\154\151\145\156\164\000\000\123\164\145\160\163\000\000\000\040\164\151\155\145\163",
         "\113\154\151\145\156\000\000\000\114\141\156\147\153\141\150\000\040\153\141\154\151\000"},
        {0x5143b0, 15, "\105\166\141\144\145\000\000\000\101\167\141\153\145\156\000",
         "\110\151\156\144\141\162\000\000\102\141\156\147\153\151\164"},
        {0x514434, 2, "\117\113",
         "\131\141"},
        {0x514970, 6, "\105\155\160\164\171\000",
         "\113\157\163\157\156\147"},
        };
        FILE *f = std::fopen(base.c_str(), "rb");
        if (f == nullptr)
            return false;
        std::string elf;
        char buf[1 << 16];
        size_t n;
        while ((n = std::fread(buf, 1, sizeof(buf), f)) > 0)
            elf.append(buf, n);
        std::fclose(f);
        for (const Change &c : changes)
        {
            if (c.at + c.len > elf.size() || std::memcmp(elf.data() + c.at, c.from, c.len) != 0)
                return false;
            std::memcpy(&elf[c.at], c.to, c.len);
        }
        f = std::fopen(out.c_str(), "wb");
        if (f == nullptr)
            return false;
        const bool ok = std::fwrite(elf.data(), 1, elf.size(), f) == elf.size();
        return std::fclose(f) == 0 && ok;
    }

    // hl_env.txt: HL_MODINTERP=0 goes back to running the original program for a mod with its own code
    bool modInterp()
    {
        const char *v = std::getenv("HL_MODINTERP");
        return v == nullptr || v[0] != '0';
    }

    // mod/<id>/disc: the launcher writes region=jp in mod/<id>/mod.properties for a mod of the Japanese disc
    bool modForThisDisc(const std::string &disc)
    {
        bool japan = false;
        if (FILE *p = std::fopen((disc + "/../mod.properties").c_str(), "r"))
        {
            char line[256];
            while (std::fgets(line, sizeof(line), p))
                japan = japan || std::strncmp(line, "region=jp", 9) == 0;
            std::fclose(p);
        }
#if defined(HL_JP)
        return japan;
#else
        return !japan;
#endif
    }

    bool sameCodeAsBase(const std::string &base, const std::string &mod)
    {
        auto readAll = [](const std::string &path, std::string &out) {
            FILE *f = std::fopen(path.c_str(), "rb");
            if (f == nullptr)
                return false;
            char buf[1 << 16];
            size_t n;
            while ((n = std::fread(buf, 1, sizeof(buf), f)) > 0)
                out.append(buf, n);
            std::fclose(f);
            return true;
        };
        std::string a, b;
        if (!readAll(base, a) || !readAll(mod, b) || a.size() < 0x34 || a.size() != b.size())
            return false;
        uint32_t phoff = 0;
        uint16_t phnum = 0;
        std::memcpy(&phoff, a.data() + 0x1c, 4);
        std::memcpy(&phnum, a.data() + 0x2c, 2);
        if (std::memcmp(a.data(), b.data(), 0x34) != 0 || phoff + phnum * 32u > a.size() ||
            std::memcmp(a.data() + phoff, b.data() + phoff, phnum * 32u) != 0)
            return false;
        uint32_t off = 0, vaddr = 0, filesz = 0;
        std::memcpy(&off, a.data() + phoff + 4, 4);
        std::memcpy(&vaddr, a.data() + phoff + 8, 4);
        std::memcpy(&filesz, a.data() + phoff + 16, 4);
        static const uint32_t kCode[][2] = {{0x100000u, 0x3d5760u}, {0x5e3a00u, 0x5e7208u}};
        for (const auto &r : kCode)
        {
            if (r[0] < vaddr || r[1] > vaddr + filesz || off + (r[1] - vaddr) > a.size())
                return false;
            if (std::memcmp(a.data() + off + (r[0] - vaddr), b.data() + off + (r[0] - vaddr), r[1] - r[0]) != 0)
                return false;
        }
        return true;
    }
}

namespace
{
    const char TAG[] = "NSUN5";
    std::atomic<bool> g_quit{false};
    std::atomic<unsigned> g_touchButtons{0};
    std::atomic<unsigned> g_touchAxes{0x80808080u};

    int g_pipe[2];
    FILE *g_log = nullptr;

    void *logThread(void *)
    {
        char buf[2048];
        size_t used = 0;
        for (;;)
        {
            const ssize_t n = read(g_pipe[0], buf + used, sizeof(buf) - 1 - used);
            if (n <= 0)
            {
                if (n < 0 && errno == EINTR)
                    continue;
                break;
            }
            used += static_cast<size_t>(n);
            for (;;)
            {
                char *nl = static_cast<char *>(std::memchr(buf, '\n', used));
                size_t len = nl ? static_cast<size_t>(nl - buf) : used == sizeof(buf) - 1 ? used : 0;
                if (len == 0 && !nl)
                    break;
                buf[len] = '\0';
                __android_log_write(ANDROID_LOG_INFO, TAG, buf);
                if (g_log)
                {
                    std::fprintf(g_log, "%s\n", buf);
                    std::fflush(g_log);
                }
                len += nl != nullptr;
                std::memmove(buf, buf + len, used - len);
                used -= len;
            }
        }
        return nullptr;
    }

    void redirectOutput(const std::string &dir)
    {
        const std::string path = dir + "/nsun5.log", old = dir + "/sistem/nsun5_log.1.txt", older = dir + "/sistem/nsun5_log.2.txt";
        std::rename(old.c_str(), older.c_str());
        std::rename(path.c_str(), old.c_str());
        g_log = std::fopen(path.c_str(), "w");
        setvbuf(stdout, nullptr, _IOLBF, 0);
        setvbuf(stderr, nullptr, _IONBF, 0);
        if (pipe(g_pipe) == 0)
        {
            dup2(g_pipe[1], 1);
            dup2(g_pipe[1], 2);
            pthread_t th;
            pthread_create(&th, nullptr, logThread, nullptr);
            pthread_detach(th);
        }
    }

    struct GsxArgs
    {
        void *ring;
        void *window;
        int width, height;
        const char *root;
        const char *ini;
        const char *renderer;
        float upscale;
        const char *driverDir;
        const char *driverLib;
        const char *hookDir;
    };

    struct Settings
    {
        int scale4 = 4;
        int filter = 0;
        int aspectMilli = 2333;
        int resPct = 100;
        int fpsMode = 30;
        int vsync = 0;
        uint32_t fxOff = 0;
        int zeroFg = 0;
    };
    Settings g_settings;
    bool g_lightMode = false;

    // PGO recording build: the counters are written to <game folder>/pgo every 30 s, because Android kills the
    // app without running exit handlers. Each write replaces this run's file with its totals so far.
    void startProfileRecording(const std::string &root)
    {
#if defined(HL_PGO_RECORD)
        const std::string dir = root + "/pgo";
        mkdir(dir.c_str(), 0770);
        static std::string file;
        file = dir + "/nsun5_" + std::to_string(static_cast<long long>(std::time(nullptr))) + ".profraw";
        static const std::string part = file + ".part";
        __llvm_profile_set_filename(part.c_str());
        std::thread([] {
            for (;;)
            {
                std::this_thread::sleep_for(std::chrono::seconds(30));
                // The runtime appends to an existing file, so write a fresh one and swap it in.
                std::remove(part.c_str());
                const int r = __llvm_profile_write_file();
                if (r == 0)
                    std::rename(part.c_str(), file.c_str());
                std::fprintf(stderr, "[pgo] profile written: %d\n", r);
            }
        }).detach();
        std::fprintf(stderr, "[pgo] RECORDING build, slower than normal: %s\n", file.c_str());
#else
        (void)root;
#if defined(HL_PGO_USE)
        std::fprintf(stderr, "[pgo] build optimised with a recorded profile\n");
#endif
#endif
    }

    // The renderer thread ("CPU Thread") is heavy in fights, but the thread placement of hl_perf only knows the
    // EE, the VU1 and PCSX2's "GS": left alone it can end up on a small core. Put it on the fast ones.
    // Setting "Renderer di Core Besar" (HL_PIN_RENDER=0 turns it off).
    void placeRenderThread()
    {
        const char *want = std::getenv("HL_PIN_RENDER");
        if (want && want[0] == '0')
            return;
        int capacity[32] = {};
        int count = 0, lowest = 1 << 30;
        for (; count < 32; ++count)
        {
            char path[96];
            std::snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/cpu_capacity", count);
            FILE *f = std::fopen(path, "r");
            const bool ok = f && std::fscanf(f, "%d", &capacity[count]) == 1;
            if (f)
                std::fclose(f);
            if (!ok)
                break;
            lowest = capacity[count] < lowest ? capacity[count] : lowest;
        }
        cpu_set_t fast;
        CPU_ZERO(&fast);
        for (int i = 0; i < count; ++i)
            if (capacity[i] > lowest)
                CPU_SET(i, &fast);
        const int pinned = CPU_COUNT(&fast) > 0 ? sched_setaffinity(0, sizeof(fast), &fast) : -1;
        const int niced = setpriority(PRIO_PROCESS, 0, -8); // 0: this thread, on Linux
        std::fprintf(stderr, "[perf] pin renderer to %d fast core(s): %d, priority: %d\n", CPU_COUNT(&fast), pinned, niced);
    }

    // The choices of the "Rasio Layar" setting: 0 = stretched to the screen; anything else falls back to 21:9.
    int validAspect(int milli)
    {
        return (milli == 0 || milli == 1333 || milli == 1778 || milli == 2333) ? milli : 2333;
    }

    void loadSettings(const std::string &path)
    {
        FILE *fp = std::fopen(path.c_str(), "r");
        if (!fp)
            return;
        char line[128];
        bool skipIntro = false, nativeRender = false, accurate = false;
        bool pinRender = true;
        int frameGen = 1; // the default of the setting
        int gpuApi = -1;
        while (std::fgets(line, sizeof(line), fp))
        {
            char *eq = std::strchr(line, '=');
            if (!eq)
                continue;
            *eq = '\0';
            const int v = std::atoi(eq + 1);
            if (!std::strcmp(line, "scale4"))
                g_settings.scale4 = v;
            else if (!std::strcmp(line, "filter"))
                g_settings.filter = v;
            else if (!std::strcmp(line, "aspect_milli"))
                g_settings.aspectMilli = validAspect(v);
            else if (!std::strcmp(line, "res_pct"))
                g_settings.resPct = (v < 20) ? 20 : (v > 200 ? 200 : v);
            else if (!std::strcmp(line, "fps_mode"))
                g_settings.fpsMode = (v == 0 || v == 30 || v == 60 || v == 120 || v == 144 || v == 240) ? v : 60;
            else if (!std::strcmp(line, "vsync"))
                g_settings.vsync = v != 0 ? 1 : 0;
            else if (!std::strcmp(line, "skip_intro"))
                skipIntro = v != 0;
            else if (!std::strcmp(line, "fx_off"))
                g_settings.fxOff = static_cast<uint32_t>(v < 0 ? 0 : v) & 1u; // shadows only
            else if (!std::strcmp(line, "framegen"))
                frameGen = ((v >= 2 && v <= 4) || (v >= 12 && v <= 14)) ? v : 1;
            else if (!std::strcmp(line, "pin_render"))
                pinRender = v != 0;
            else if (!std::strcmp(line, "gfx_accurate"))
                accurate = v != 0;
            else if (!std::strcmp(line, "gs_ref") && v != 0)
            {
                setenv("HL_GS_MODE", "rr-cpu", 0); // hl_env.txt wins
                std::fprintf(stderr, "nsun5: gs_ref=1, renderer referensi (CPU)\n");
            }
            else if (!std::strcmp(line, "text_id"))
                hl_game::g_textId = v != 0;
            else if (!std::strcmp(line, "dr_unlock_all"))
                hl_game::g_unlockAll = v != 0;
            else if (!std::strcmp(line, "dr_fps60"))
            {
                const bool envHad = (std::getenv("HL_FPS60") != nullptr);
                setenv("HL_FPS60", v != 0 ? "1" : "0", 1);
                std::fprintf(stderr, "nsun5: dr_fps60=%d -> HL_FPS60=%s (envHad=%d)\n",
                             v, v != 0 ? "1" : "0", envHad ? 1 : 0);
            }
            else if (!std::strcmp(line, "special_one"))
                hl_game::g_specialOn = false;
            else if (!std::strcmp(line, "special_button"))
                hl_game::g_specialMask = static_cast<uint32_t>(v);
            else if (!std::strcmp(line, "mash_percent"))
                hl_game::g_mashPercent = v;
            else if (!std::strcmp(line, "gpu_api"))
                gpuApi = v;
        }
        std::fclose(fp);
        if (accurate)
            setenv("HL_GS_AFAIL", "1", 0);
        if (skipIntro && std::getenv("HL_PADROUTE") == nullptr)
            setenv("HL_SKIP_INTRO", "1", 0); // v2.82: as Hidden Leaf, all three opening films
        if (!nativeRender)
            setenv("HL_NATIVE", "0", 0);
        if (gpuApi >= 0)
            setenv("HL_GS_API", gpuApi == 1 ? "gl" : "vulkan", 0);
        // The game stays on its own 50 Hz (true speed). Extra pictures and the compiled VU1 blocks are settings.
        setenv("HL_FRAMEGEN", std::to_string(frameGen).c_str(), 0); // hl_env.txt wins
        // The exact drawing path goes with "Akurasi Grafis"; no separate hidden switch can stay off.
        if (accurate)
            setenv("HL_VUNATIVE", "0", 0);
        if (!pinRender)
            setenv("HL_PIN_RENDER", "0", 0);
        std::fprintf(stderr, "nsun5: fps_mode=%d (env HL_VBLANK_US=%s HL_GFX_DIV=%s)\n",
                     g_settings.fpsMode,
                     std::getenv("HL_VBLANK_US") ? std::getenv("HL_VBLANK_US") : "(native)",
                     std::getenv("HL_GFX_DIV") ? std::getenv("HL_GFX_DIV") : "(native)");
    }

    struct GsxVideo
    {
        float upscale;
        int filter;
        float aspect;
        float hudScale;
        int fpsMode;
    };
    void (*g_gsxSetVideo)(const GsxVideo *) = nullptr;
    void (*g_gsxSetResPct)(int) = nullptr;
    void (*g_gsxSetZeroFg)(int) = nullptr;
    void (*g_gsxSetVsync)(int) = nullptr;
    void (*g_gsxSetFxOff)(uint32_t) = nullptr;
    int (*g_gsxPresentRate)() = nullptr;
#if defined(HL_USE_NATIVE_SEAMS)
    std::unique_ptr<hl::audio::Backend> g_audioBackend;
    std::unique_ptr<hl::vu1::Processor> g_vu1Processor;
    std::unique_ptr<hl::gfx::Renderer> g_gfxRenderer;
#endif
    int g_windowW = 0, g_windowH = 0;

    void applyVideo()
    {
        const bool isFullStretch = (g_settings.aspectMilli == 0);
        const float screen = g_windowH > 0 ? static_cast<float>(g_windowW) / static_cast<float>(g_windowH) : 4.0f / 3.0f;
        float shape = !isFullStretch ? static_cast<float>(g_settings.aspectMilli) / 1000.0f : screen;
        if (shape > screen)
            shape = screen;
        const float game = 4.0f / 3.0f;
        const float x = (!isFullStretch && shape > game + 0.01f) ? game / shape : 1.0f;
        hl_game::g_cameraXScale.store(x, std::memory_order_relaxed);
        hl_game::g_want120.store(false, std::memory_order_relaxed); // v2.45: 120 logic is not correct yet
        hl_game::g_want60.store(g_settings.fpsMode == 0 || g_settings.fpsMode >= 60, std::memory_order_relaxed);
        if (g_gsxSetVideo)
        {
            const float outAspect = isFullStretch ? 0.0f : (x < 1.0f ? shape : game);
            const GsxVideo v{static_cast<float>(g_settings.scale4) / 4.0f, g_settings.filter, outAspect, x, g_settings.fpsMode};
            g_gsxSetVideo(&v);
        }
    }

    void writeIni(const std::string &path, float upscale)
    {
        FILE *f = std::fopen(path.c_str(), "w");
        if (!f)
            return;
        const bool zeroFgOn = !hl_online::active() && g_settings.zeroFg >= 2;
        std::fprintf(f,
                     "; Ultimate Ninja 5 on PCSX2's GS: written by the game at every start\n"
                     "[EmuCore/GS]\n"
                     "upscale_multiplier = %g\n"
                     "MaxAnisotropy = 0\n"
                     "filter = 2\n"
                     "fxaa = %s\n"
                     "CASMode = %d\n"
                     "linear_present_mode = %d\n"
                     "AspectRatio = 4:3\n"
                     "OsdShowFPS = %s\n"
                     "VsyncEnable = 0\n"
                     "pcrtc_antiblur = false\n"
                     "UserHacks = false\n"
                     "ForceMaliFramebufferFetch = true\n"
                     "DumpReplaceableTextures = false\n"
                     "ZeroFGEnabled = %s\n"
                     "ZeroFGMode = 7\n"
                     "ZeroFGMultiplier = %d\n",
                     static_cast<double>(upscale), g_settings.filter == 2 ? "true" : "false", g_settings.filter == 3 ? 1 : 0, g_settings.filter == 1 ? 2 : 1,
                     std::getenv("HL_PERF") ? "true" : "false",
                     zeroFgOn ? "true" : "false",
                     (g_settings.zeroFg >= 2 && g_settings.zeroFg <= 4) ? g_settings.zeroFg : 2);
        {
            const char *split = std::getenv("HL_GS_SPLIT");
            const char *nat = std::getenv("HL_NATIVE");
            const char *api = std::getenv("HL_GS_API");
            char platform[PROP_VALUE_MAX] = {};
            __system_property_get("ro.board.platform", platform);
            const bool gsOnly = nat != nullptr && nat[0] == '0' && (api == nullptr || std::strcmp(api, "gl") != 0);
            const bool splitPlatform = std::strcmp(platform, "trinket") == 0 ||
                                       std::strcmp(platform, "bengal") == 0 ||
                                       std::strcmp(platform, "khaje") == 0;
            const bool on = split != nullptr ? split[0] == '1' : (g_lightMode && gsOnly && splitPlatform && !zeroFgOn);
            if (on)
            {
                std::fprintf(f, "GSBackThreadMode = 1\n");
                setenv("HL_PIN_IOP", "rest", 0);
            }
            std::fprintf(stderr, "nsun5: GS in %s (platform %s, zeroFg %s)\n", on ? "two threads" : "one thread", platform, zeroFgOn ? "on" : "off");
        }
        if (const char *extra = std::getenv("HL_GS_EXTRA"))
        {
            std::string text = extra;
            for (char &c : text)
                if (c == ';')
                    c = '\n';
            std::fprintf(f, "%s\n", text.c_str());
        }
        std::fclose(f);
    }

#if defined(HL_NO_SDL3)
    void *windowHandle(int *pw, int *ph) { return hl::native_platform::State::instance().window(pw, ph); }
#else
    void *windowHandle(SDL_Window *w, int *pw, int *ph)
    {
        SDL_GetWindowSizeInPixels(w, pw, ph);
        return SDL_GetPointerProperty(SDL_GetWindowProperties(w), SDL_PROP_WINDOW_ANDROID_WINDOW_POINTER, nullptr);
    }

    SDL_Gamepad *g_pad = nullptr;
#endif

    std::atomic<bool> g_padHeld{false};

    void updatePad()
    {
        unsigned buttons = g_touchButtons.load(std::memory_order_relaxed);
        unsigned axes = g_touchAxes.load(std::memory_order_relaxed);
#if !defined(HL_NO_SDL3)
        if (g_pad && !SDL_GamepadConnected(g_pad))
        {
            SDL_CloseGamepad(g_pad);
            g_pad = nullptr;
        }
        if (!g_pad)
        {
            int count = 0;
            if (SDL_JoystickID *ids = SDL_GetGamepads(&count))
            {
                if (count > 0)
                    g_pad = SDL_OpenGamepad(ids[0]);
                SDL_free(ids);
            }
        }
        if (g_pad)
        {
            static const struct { SDL_GamepadButton b; unsigned bit; } kMap[] = {
                {SDL_GAMEPAD_BUTTON_BACK, 0x0001u}, {SDL_GAMEPAD_BUTTON_LEFT_STICK, 0x0002u}, {SDL_GAMEPAD_BUTTON_RIGHT_STICK, 0x0004u},
                {SDL_GAMEPAD_BUTTON_START, 0x0008u}, {SDL_GAMEPAD_BUTTON_DPAD_UP, 0x0010u}, {SDL_GAMEPAD_BUTTON_DPAD_RIGHT, 0x0020u},
                {SDL_GAMEPAD_BUTTON_DPAD_DOWN, 0x0040u}, {SDL_GAMEPAD_BUTTON_DPAD_LEFT, 0x0080u}, {SDL_GAMEPAD_BUTTON_LEFT_SHOULDER, 0x0400u},
                {SDL_GAMEPAD_BUTTON_RIGHT_SHOULDER, 0x0800u}, {SDL_GAMEPAD_BUTTON_NORTH, 0x1000u}, {SDL_GAMEPAD_BUTTON_EAST, 0x2000u},
                {SDL_GAMEPAD_BUTTON_SOUTH, 0x4000u}, {SDL_GAMEPAD_BUTTON_WEST, 0x8000u}};
            for (const auto &m : kMap)
                if (SDL_GetGamepadButton(g_pad, m.b))
                    buttons |= m.bit;
            if (SDL_GetGamepadAxis(g_pad, SDL_GAMEPAD_AXIS_LEFT_TRIGGER) > 16000)
                buttons |= 0x0100u;
            if (SDL_GetGamepadAxis(g_pad, SDL_GAMEPAD_AXIS_RIGHT_TRIGGER) > 16000)
                buttons |= 0x0200u;
            if ((axes & 0xFFFFu) == 0x8080u)
            {
                const auto axis = [](int v) { return static_cast<unsigned>((v + 32768) >> 8) & 0xFFu; };
                const unsigned lx = axis(SDL_GetGamepadAxis(g_pad, SDL_GAMEPAD_AXIS_LEFTX));
                const unsigned ly = axis(SDL_GetGamepadAxis(g_pad, SDL_GAMEPAD_AXIS_LEFTY));
                const unsigned rx = axis(SDL_GetGamepadAxis(g_pad, SDL_GAMEPAD_AXIS_RIGHTX));
                const unsigned ry = axis(SDL_GetGamepadAxis(g_pad, SDL_GAMEPAD_AXIS_RIGHTY));
                axes = lx | ly << 8 | rx << 16 | ry << 24;
            }
        }
#endif
        if (g_padHeld.load(std::memory_order_relaxed))
        {
            buttons = 0u;
            axes = 0x80808080u;
        }
        g_hlPadButtons.store(buttons, std::memory_order_relaxed);
        g_hlPadAxes.store(axes, std::memory_order_relaxed);
    }

    void loadEnvFile(const std::string &path)
    {
        FILE *fp = std::fopen(path.c_str(), "r");
        if (!fp)
            return;
        char *line = nullptr;
        size_t capacity = 0u;
        while (getline(&line, &capacity, fp) != -1)
        {
            line[std::strcspn(line, "\r\n")] = '\0';
            char *eq = std::strchr(line, '=');
            if (line[0] != '#' && eq)
            {
                *eq = '\0';
                setenv(line, eq + 1, 1);
                std::fprintf(stderr, "nsun5: env %s=%s\n", line, eq + 1);
            }
        }
        std::free(line);
        std::fclose(fp);
    }

    void faultHandler(int sig, siginfo_t *si, void *ctx)
    {
        const mcontext_t &m = static_cast<ucontext_t *>(ctx)->uc_mcontext;
        Dl_info info{};
        dladdr(reinterpret_cast<void *>(m.pc), &info);
        std::fprintf(stderr, "nsun5: signal %d at address %p, pc %p (%s+0x%lx, %s)\n", sig, si->si_addr, reinterpret_cast<void *>(m.pc),
                     info.dli_fname ? info.dli_fname : "?", static_cast<unsigned long>(m.pc - reinterpret_cast<uintptr_t>(info.dli_fbase)),
                     info.dli_sname ? info.dli_sname : "?");
        for (int i = 0; i < 31; i += 4)
            std::fprintf(stderr, "nsun5:  x%-2d %016llx %016llx %016llx %016llx\n", i, static_cast<unsigned long long>(m.regs[i]),
                         static_cast<unsigned long long>(i + 1 < 31 ? m.regs[i + 1] : 0), static_cast<unsigned long long>(i + 2 < 31 ? m.regs[i + 2] : 0),
                         static_cast<unsigned long long>(i + 3 < 31 ? m.regs[i + 3] : 0));
        std::fprintf(stderr, "nsun5:  sp %016llx\n", static_cast<unsigned long long>(m.sp));
        usleep(200000);
        signal(sig, SIG_DFL);
        raise(sig);
    }

    void installFaultHandler()
    {
        struct sigaction sa{};
        sa.sa_sigaction = faultHandler;
        sa.sa_flags = SA_SIGINFO | SA_ONSTACK;
        sigemptyset(&sa.sa_mask);
        sigaction(SIGSEGV, &sa, nullptr);
        sigaction(SIGBUS, &sa, nullptr);
    }

    void fail(const char *message)
    {
        std::fprintf(stderr, "nsun5: %s\n", message);
#if defined(HL_NO_SDL3)
        hl::native_platform::showError(message);
#else
        SDL_ShowSimpleMessageBox(SDL_MESSAGEBOX_ERROR, "NSUN5", message, nullptr);
#endif
    }
}

extern "C" JNIEXPORT void JNICALL Java_nsun5_port_engine_TouchBridge_nativeSetPad(JNIEnv *, jclass, jint buttons, jint lx, jint ly,
                                                                                              jint rx, jint ry)
{
    static const bool s_padLog = std::getenv("HL_PAD_LOG") != nullptr;
    if (s_padLog && static_cast<unsigned>(buttons) != g_touchButtons.load(std::memory_order_relaxed))
        std::fprintf(stderr, "[pad] v%u %llu ms touch %04x\n", hl_game::g_vsync.load(std::memory_order_relaxed),
                     static_cast<unsigned long long>(HL_TICKS()), static_cast<unsigned>(buttons));
    g_touchButtons.store(static_cast<unsigned>(buttons), std::memory_order_relaxed);
    g_touchAxes.store(static_cast<unsigned>(lx & 0xFF) | static_cast<unsigned>(ly & 0xFF) << 8 | static_cast<unsigned>(rx & 0xFF) << 16 |
                          static_cast<unsigned>(ry & 0xFF) << 24,
                      std::memory_order_relaxed);
}
extern "C" JNIEXPORT jboolean JNICALL Java_nsun5_port_engine_TouchBridge_nativeMenuOpen(JNIEnv *, jclass) { return JNI_FALSE; }
extern "C" JNIEXPORT jint JNICALL Java_nsun5_port_engine_TouchBridge_nativeScene(JNIEnv *, jclass) { return hl_game::scene(); }
extern "C" JNIEXPORT jint JNICALL Java_nsun5_port_engine_TouchBridge_nativeDivider(JNIEnv *, jclass) { return hl_game::divider(); }
extern "C" JNIEXPORT jint JNICALL Java_nsun5_port_engine_TouchBridge_nativePresentRate(JNIEnv *, jclass) { return g_gsxPresentRate ? g_gsxPresentRate() : 0; }
extern "C" JNIEXPORT void JNICALL Java_nsun5_port_engine_TouchBridge_nativeSetPaused(JNIEnv *, jclass, jboolean paused)
{
    hl_game::g_paused.store(paused ? 1 : 0, std::memory_order_release);
#if defined(HL_USE_NATIVE_SEAMS)
    if (g_audioBackend)
        g_audioBackend->setPaused(paused);
    else
        hl_spu2_pause(paused);
#else
    hl_spu2_pause(paused);
#endif
}
extern "C" void hl_game_set_divider(int div);
extern "C" JNIEXPORT void JNICALL Java_nsun5_port_engine_TouchBridge_nativeSetVideo(JNIEnv *, jclass, jint scale4, jint filter, jint aspectMilli, jint fpsMode)
{
    g_settings.scale4 = scale4;
    g_settings.filter = filter;
    g_settings.aspectMilli = validAspect(aspectMilli);
    g_settings.fpsMode = (fpsMode == 0 || fpsMode == 30 || fpsMode == 60 || fpsMode == 90 || fpsMode == 120 || fpsMode == 144 || fpsMode == 240) ? fpsMode : 60;
    hl_game_set_divider(0);
    applyVideo();
}
extern "C" JNIEXPORT void JNICALL Java_nsun5_port_engine_TouchBridge_nativeSetZeroFg(JNIEnv *, jclass, jint multiplier)
{
    const int eff = (!hl_online::active() && (multiplier == 2 || multiplier == 3 || multiplier == 4)) ? multiplier : 0;
    g_settings.zeroFg = eff;
    if (g_gsxSetZeroFg)
        g_gsxSetZeroFg(eff);
}
extern "C" JNIEXPORT void JNICALL Java_nsun5_port_engine_TouchBridge_nativeSetResPct(JNIEnv *, jclass, jint pct)
{
    g_settings.resPct = (pct < 20) ? 20 : (pct > 200 ? 200 : pct);
    if (g_gsxSetResPct)
        g_gsxSetResPct(g_settings.resPct);
}
extern "C" JNIEXPORT void JNICALL Java_nsun5_port_engine_TouchBridge_nativeSetVsync(JNIEnv *, jclass, jboolean enabled)
{
    g_settings.vsync = enabled ? 1 : 0;
    if (g_gsxSetVsync)
        g_gsxSetVsync(g_settings.vsync);
}
extern "C" JNIEXPORT void JNICALL Java_nsun5_port_engine_TouchBridge_nativeSetFxOff(JNIEnv *, jclass, jint mask)
{
    g_settings.fxOff = static_cast<uint32_t>(mask < 0 ? 0 : mask);
    if (g_gsxSetFxOff)
        g_gsxSetFxOff(g_settings.fxOff);
}
// Live from the in-game menu, no restart. The renderer's setters are looked up like the ones above.
extern "C" JNIEXPORT void JNICALL Java_nsun5_port_engine_TouchBridge_nativeSetFrameGen(JNIEnv *, jclass, jint n)
{
    if (auto set = reinterpret_cast<void (*)(int)>(dlsym(RTLD_DEFAULT, "Nsun5Gsx_SetFrameGen")))
        set(n);
}
extern "C" JNIEXPORT void JNICALL Java_nsun5_port_engine_TouchBridge_nativeSetAccurate(JNIEnv *, jclass, jboolean on)
{
    if (auto set = reinterpret_cast<void (*)(int)>(dlsym(RTLD_DEFAULT, "Nsun5Gsx_SetAccurate")))
        set(on != JNI_FALSE ? 1 : 0);
}
extern "C" JNIEXPORT void JNICALL Java_nsun5_port_engine_TouchBridge_nativeSetTextId(JNIEnv *, jclass, jboolean on)
{
    hl_game::g_textId.store(on != JNI_FALSE, std::memory_order_relaxed);
}
extern "C" JNIEXPORT void JNICALL Java_nsun5_port_engine_TouchBridge_nativeSetAppIndo(JNIEnv *, jclass, jboolean on)
{
    hl_game::g_appIndo.store(on != JNI_FALSE, std::memory_order_relaxed);
}
extern "C" JNIEXPORT void JNICALL Java_nsun5_port_engine_TouchBridge_nativeSetAssist(JNIEnv *, jclass, jint specialOne, jint specialButton, jint mashPercent)
{
    if (hl_online::active())
        return;
    (void)specialOne;
    hl_game::g_specialOn.store(false, std::memory_order_relaxed);
    if (specialButton != 0)
        hl_game::g_specialMask.store(static_cast<uint32_t>(specialButton), std::memory_order_relaxed);
    hl_game::g_mashPercent.store(mashPercent, std::memory_order_relaxed);
}
extern "C" JNIEXPORT void JNICALL Java_nsun5_port_engine_TouchBridge_nativeSetMenuOnline(JNIEnv *, jclass, jboolean on)
{
    hl_game::g_menuOnline.store(on != JNI_FALSE && !hl_online::active(), std::memory_order_relaxed);
}
extern "C" JNIEXPORT jint JNICALL Java_nsun5_port_engine_TouchBridge_nativeOnlineMenu(JNIEnv *, jclass) { return hl_game::g_onlineMenu.load(std::memory_order_relaxed); }
extern "C" JNIEXPORT jint JNICALL Java_nsun5_port_engine_TouchBridge_nativeMenuTap(JNIEnv *, jclass, jfloat nx, jfloat ny) { return hl_game::menuTap(nx, ny); }
extern "C" JNIEXPORT jint JNICALL Java_nsun5_port_engine_TouchBridge_nativeP1CharId(JNIEnv *, jclass) { return hl_game::g_p1CharId.load(std::memory_order_relaxed); }
extern "C" JNIEXPORT jstring JNICALL Java_nsun5_port_engine_TouchBridge_nativeMatchResult(JNIEnv *env, jclass)
{
    char buf[128];
    std::snprintf(buf, sizeof(buf), "fight=%d;win_fight=%d;winner=%d;p1char=%d;p2char=%d",
                  hl_game::g_fightCount.load(std::memory_order_acquire),
                  hl_game::g_lastWinFight.load(std::memory_order_acquire),
                  hl_game::g_lastWinner.load(std::memory_order_acquire),
                  hl_game::g_p1CharId.load(std::memory_order_relaxed),
                  hl_game::g_p2CharId.load(std::memory_order_relaxed));
    return env->NewStringUTF(buf);
}
extern "C" JNIEXPORT void JNICALL Java_nsun5_port_engine_TouchBridge_nativeSetPadHeld(JNIEnv *, jclass, jboolean held)
{
    g_padHeld.store(held != JNI_FALSE, std::memory_order_relaxed);
}
extern "C" JNIEXPORT jstring JNICALL Java_nsun5_port_engine_TouchBridge_nativePerfLine(JNIEnv *env, jclass) { return env->NewStringUTF(hl_perf::line()); }

#if defined(HL_NO_SDL3)
extern "C" __attribute__((visibility("default"))) int hl_nsun5_main(int argc, char *argv[])
#else
extern "C" __attribute__((visibility("default"))) int SDL_main(int argc, char *argv[])
#endif
{
    const std::string root = argc > 1 ? argv[1] : ".";
    const std::string libDir = argc > 2 ? argv[2] : "";
    const std::string driverDir = argc > 3 ? argv[3] : "";
    const std::string driverLib = argc > 4 ? argv[4] : "";
    const std::string iso = argc > 5 ? argv[5] : "";
    const std::string sys = root + "/sistem";
    const std::string data = root + "/cache/boot";
    mkdir(sys.c_str(), 0775);
    redirectOutput(root);
    startProfileRecording(sys);
    std::fprintf(stderr, "nsun5: NSUN5, Ultimate Ninja 5 engine\n");
    loadEnvFile(sys + "/hl_env.txt");
    // v2.92: the thread dump (HL_EE_DUMP), sound onset (HL_SND_ONSET) and RPC log (HL_RPC_LOG) are off in
    // normal play. The first two can be switched on again with a line in hl_env.txt.
    std::fprintf(stderr, "nsun5: renderer GS = v1.20, ultrawide seperti v2.51 (v2.58)\n");
    {
        // Diagnostik sekali jalan: data fighter ditulis ke log. Mati sendiri
        // setelah satu fight terekam, atau setelah 3 kali buka.
        const std::string done = sys + "/diag_v181.done", tries = sys + "/diag_v181.try";
        int n = 0;
        if (FILE *t = std::fopen(tries.c_str(), "r")) { if (std::fscanf(t, "%d", &n) != 1) n = 0; std::fclose(t); }
        if (access(done.c_str(), F_OK) != 0 && n < 3)
        {
            if (FILE *t = std::fopen(tries.c_str(), "w")) { std::fprintf(t, "%d", n + 1); std::fclose(t); }
            setenv("HL_DIAG_DONE", done.c_str(), 1);
            std::fprintf(stderr, "[diag] AKTIF (percobaan %d/3): kecepatan game normal\n", n + 1);
        }
        else
            std::fprintf(stderr, "[diag] mati, game normal\n");
    }
    unsetenv("HL_RPC_LOG"); // a line left over from testing slows the game
    setenv("HL_PERF", "1", 0);
    // the VU1 program recorder is off (it hashes the microcode on every change). To record again, put
    // HL_VUCENSUS=<existing directory> in hl_env.txt
    hlProfStart();
#if defined(HL_WATCH_BUILD)
    hl_watch::setup();
#endif
    hl_game::g_gsDumpDir = sys + "/gsdumps";
    if (std::getenv("HL_GS_DUMP"))
        mkdir(hl_game::g_gsDumpDir.c_str(), 0775);
    hl_game::g_vifDumpDir = sys + "/vifdumps";
    if (std::getenv("HL_VIF_DUMP"))
        mkdir(hl_game::g_vifDumpDir.c_str(), 0775);
    loadSettings(root + "/nsun5.cfg");
    hl_online::setup(sys);
    setenv("NOMINUM_VU1", g_lightMode ? "1" : "0", 0);
    std::fprintf(stderr, "nsun5: light mode %s\n", g_lightMode ? "on" : "off");
#if defined(HL_USE_NATIVE_SEAMS)
    g_vu1Processor = hl::vu1::makeLegacyNominumProcessor();
    g_vu1Processor->setup(hl::vu1::Config{g_lightMode, true});
#else
    hl_nominum_vu1::setup();
#endif
    setenv("HL_METER", "1", 0);
    if (iso.empty())
    {
        fail("The game's disc image cannot be read. Import it again in the launcher.");
        return 1;
    }
    if (chdir(data.c_str()) != 0)
    {
        fail("The game's files are not there. Import the game again in the launcher.");
        return 1;
    }
    setenv("HL_CD_IMAGE", iso.c_str(), 1);
    if (hl_game::g_textId.load(std::memory_order_relaxed) && std::strcmp(HL_ELF, "SLES_556.05") == 0) // "Bahasa Game: Indonesia", applies from the next start
        setenv("HL_TEXTPAK", (sys + "/TEXTIND.BIN").c_str(), 1);
    else
        unsetenv("HL_TEXTPAK");
    static std::string modElf;
    {
        std::string dirs;
        if (FILE *f = std::fopen((sys + "/mod_aktif.txt").c_str(), "r"))
        {
            char line[512];
            while (std::fgets(line, sizeof(line), f))
            {
                std::string dir = line;
                while (!dir.empty() && (dir.back() == '\n' || dir.back() == '\r' || dir.back() == ' '))
                    dir.pop_back();
                if (dir.empty())
                    continue;
                if (!modForThisDisc(root + "/" + dir))
                {
                    std::fprintf(stderr, "nsun5: mod %s is for the other region, skipped\n", dir.c_str());
                    continue;
                }
                dirs += root + "/" + dir + "\n";
#ifndef HL_PACK_ID
                if (access((root + "/" + dir + "/" HL_ELF).c_str(), R_OK) == 0)
                {
                    const std::string candidate = root + "/" + dir + "/" HL_ELF;
                    if (modInterp())
                    {
                        modElf = candidate; // the engine finds what code it changed
                        std::fprintf(stderr, "nsun5: mod program %s\n", candidate.c_str());
                    }
                    else if (sameCodeAsBase(data + "/" HL_ELF, candidate))
                        modElf = candidate;
                    else
                        std::fprintf(stderr, "nsun5: mod program %s has other code and HL_MODINTERP=0; the base program runs\n", candidate.c_str());
                }
#endif
#ifdef HL_PACK_ID
                const std::string id = dir.size() > 9 && dir.compare(0, 4, "mod/") == 0 ? dir.substr(4, dir.find('/', 4) - 4) : "";
                if (id == HL_PACK_ID)
                {
                    if (FILE *p = std::fopen((root + "/mod/" + id + "/mod.properties").c_str(), "r"))
                    {
                        char prop[256];
                        while (std::fgets(prop, sizeof(prop), p))
                            if (std::strncmp(prop, "boot=", 5) == 0)
                            {
                                std::string boot = prop + 5;
                                while (!boot.empty() && (boot.back() == '\n' || boot.back() == '\r'))
                                    boot.pop_back();
                                if (access((root + "/" + dir + "/" + boot).c_str(), R_OK) == 0)
                                    modElf = root + "/" + dir + "/" + boot;
                                else if (access((data + "/" + boot).c_str(), R_OK) == 0)
                                    modElf = data + "/" + boot;
                            }
                        std::fclose(p);
                    }
                    if (modElf.empty() && access((data + "/" HL_ELF).c_str(), R_OK) == 0)
                        modElf = data + "/" HL_ELF;
                }
#endif
            }
            std::fclose(f);
        }
        if (!dirs.empty())
            setenv("HL_MODS", dirs.c_str(), 1);
#ifdef HL_PACK_ID
        if (modElf.empty())
        {
            fail("This is the code pack of a mod (" HL_PACK_ID "), and the mod is not switched on.");
            return 1;
        }
        std::fprintf(stderr, "nsun5: mod %s, program %s\n", HL_PACK_ID, modElf.c_str());
        setenv("HL_IOP_BATCH", "1024", 0);
#endif
    }
    static std::string saves = root + "/save";
    setenv("HL_MC_ROOT", saves.c_str(), 0);
    setenv("HL_IOP_THREAD", "1", 0);

#if !defined(HL_NO_SDL3)
    if (!SDL_Init(SDL_INIT_VIDEO | SDL_INIT_GAMEPAD))
    {
        fail(SDL_GetError());
        return 1;
    }
#endif
#if defined(HL_USE_NATIVE_SEAMS)
    g_audioBackend = hl::audio::makeLegacySpu2Backend();
    g_audioBackend->install();
#else
    hl_spu2_install();
#endif
    int width = 0, height = 0;
#if defined(HL_NO_SDL3)
    void *native = hl::native_platform::State::instance().waitForWindow(5000, &width, &height);
#else
    SDL_Window *window = SDL_CreateWindow("NSUN5", 0, 0, SDL_WINDOW_FULLSCREEN | SDL_WINDOW_HIGH_PIXEL_DENSITY);
    void *native = window ? windowHandle(window, &width, &height) : nullptr;
    for (int i = 0; !native && window && i < 200; ++i)
    {
        SDL_PumpEvents();
        SDL_Delay(10);
        native = windowHandle(window, &width, &height);
    }
#endif
    if (!native)
    {
        fail("No window for the game.");
        return 1;
    }

#if defined(HL_USE_NATIVE_SEAMS)
    g_gfxRenderer = hl::gfx::makeLegacyGsxRenderer();
    if (!g_gfxRenderer->load(libDir.c_str()))
    {
        fail("The renderer (libnsun5port.so) cannot be opened.");
        return 1;
    }
    const auto gsxRun = +[](const GsxArgs *a) -> int {
        hl::gfx::InitParams p;
        p.ring = a->ring;
        p.window = a->window;
        p.width = a->width;
        p.height = a->height;
        p.root = a->root;
        p.ini = a->ini;
        p.renderer = a->renderer;
        p.upscale = a->upscale;
        p.driverDir = a->driverDir;
        p.driverLib = a->driverLib;
        p.hookDir = a->hookDir;
        if (!g_gfxRenderer->init(p))
            return -1;
        return g_gfxRenderer->run();
    };
    const auto gsxSurfaceChanged = +[](void *w, int cw, int ch) { g_gfxRenderer->onSurfaceChanged(w, cw, ch); };
    const auto gsxSurfaceDestroyed = +[]() { g_gfxRenderer->onSurfaceDestroyed(); };
    const auto gsxStop = +[]() { g_gfxRenderer->stop(); };
    g_gsxSetVideo = +[](const GsxVideo *v) {
        g_gfxRenderer->setVideo(hl::gfx::VideoConfig{v->upscale, v->filter, v->aspect, v->hudScale, v->fpsMode});
    };
    g_gsxSetZeroFg = +[](int m) { g_gfxRenderer->setZeroFg(m); };
    g_gsxSetResPct = reinterpret_cast<void (*)(int)>(dlsym(RTLD_DEFAULT, "Nsun5Gsx_SetResPct"));
    g_gsxSetVsync = reinterpret_cast<void (*)(int)>(dlsym(RTLD_DEFAULT, "Nsun5Gsx_SetVsync"));
    g_gsxSetFxOff = reinterpret_cast<void (*)(uint32_t)>(dlsym(RTLD_DEFAULT, "Nsun5Gsx_SetFxOff"));
    if (g_gsxSetResPct) g_gsxSetResPct(g_settings.resPct);
    if (g_gsxSetVsync) g_gsxSetVsync(g_settings.vsync);
    if (g_gsxSetFxOff) g_gsxSetFxOff(g_settings.fxOff);
    g_gsxPresentRate = +[]() { return g_gfxRenderer->presentRate(); };
    {
        const hl::gfx::HostCallbacks cb = g_gfxRenderer->callbacks();
        hl_game::g_nativeOn = cb.nativeOn;
        hl_game::g_liveFight = cb.liveFight;
        hl_game::g_wideCameraOut = cb.wideCamera;
        hl_game::g_gsDump = cb.gsDump;
    }
#else
    const std::string gsxLib = libDir + HL_LIB;
    void *gsx = dlopen(gsxLib.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!gsx)
    {
        std::fprintf(stderr, "nsun5: %s\n", dlerror());
        fail("The renderer (libnsun5port.so) cannot be opened.");
        return 1;
    }
    const auto gsxRun = reinterpret_cast<int (*)(const GsxArgs *)>(dlsym(gsx, "Nsun5Gsx_Run"));
    const auto gsxSurfaceChanged = reinterpret_cast<void (*)(void *, int, int)>(dlsym(gsx, "Nsun5Gsx_SurfaceChanged"));
    const auto gsxSurfaceDestroyed = reinterpret_cast<void (*)(void)>(dlsym(gsx, "Nsun5Gsx_SurfaceDestroyed"));
    const auto gsxStop = reinterpret_cast<void (*)(void)>(dlsym(gsx, "Nsun5Gsx_Stop"));
    g_gsxSetVideo = reinterpret_cast<void (*)(const GsxVideo *)>(dlsym(gsx, "Nsun5Gsx_SetVideo"));
    g_gsxSetZeroFg = reinterpret_cast<void (*)(int)>(dlsym(gsx, "Nsun5Gsx_SetZeroFg"));
    g_gsxSetResPct = reinterpret_cast<void (*)(int)>(dlsym(gsx, "Nsun5Gsx_SetResPct"));
    g_gsxSetVsync = reinterpret_cast<void (*)(int)>(dlsym(gsx, "Nsun5Gsx_SetVsync"));
    g_gsxSetFxOff = reinterpret_cast<void (*)(uint32_t)>(dlsym(gsx, "Nsun5Gsx_SetFxOff"));
    if (g_gsxSetResPct) g_gsxSetResPct(g_settings.resPct);
    if (g_gsxSetVsync) g_gsxSetVsync(g_settings.vsync);
    if (g_gsxSetFxOff) g_gsxSetFxOff(g_settings.fxOff);
    g_gsxPresentRate = reinterpret_cast<int (*)()>(dlsym(gsx, "Nsun5Gsx_PresentRate"));
    hl_game::g_nativeOn = reinterpret_cast<bool (*)()>(dlsym(gsx, "Nsun5Gsx_NativeOn"));
    hl_game::g_liveFight = reinterpret_cast<void (*)(bool)>(dlsym(gsx, "Nsun5Gsx_LiveFight"));
    hl_game::g_wideCameraOut = reinterpret_cast<void (*)(bool)>(dlsym(gsx, "Nsun5Gsx_WideCamera"));
    hl_game::g_stretchOut = reinterpret_cast<void (*)(bool)>(dlsym(gsx, "Nsun5Gsx_Stretch"));
    hl_game::g_gsDump = reinterpret_cast<void (*)(const char *, int)>(dlsym(gsx, "Nsun5Gsx_GsDump"));
#endif
    if (auto setFrameGen = reinterpret_cast<void (*)(int)>(dlsym(RTLD_DEFAULT, "Nsun5Gsx_SetFrameGen")))
    {
        const char *fg = std::getenv("HL_FRAMEGEN");
        setFrameGen(fg ? std::atoi(fg) : 2);
    }
    g_windowW = width;
    g_windowH = height;
    applyVideo();
    if (!gsxRun || !gsxSurfaceChanged || !gsxSurfaceDestroyed || !gsxStop)
    {
        fail("The renderer (libnsun5port.so) is not the expected one.");
        return 1;
    }

#ifndef HL_PACK_ID
    if (modElf.empty() && hl_game::g_textId.load(std::memory_order_relaxed) && std::strcmp(HL_ELF, "SLES_556.05") == 0)
    {
        const std::string dir = root + "/cache/indo";
        mkdir(dir.c_str(), 0775);
        if (writeIndoElf(data + "/" HL_ELF, dir + "/" HL_ELF))
            modElf = dir + "/" HL_ELF;
        std::fprintf(stderr, "nsun5: indo program %s\n", modElf.empty() ? "not made, base runs" : "used");
    }
#endif
    static std::string elf = modElf.empty() ? data + "/" HL_ELF : modElf;
    std::thread([] {
        static char arg0[] = "ps2EntryRunner";
        static char *args[] = {arg0, elf.data(), nullptr};
        const int code = ps2x_runtime_main(2, args);
        std::fprintf(stderr, "nsun5: the game ended (%d)\n", code);
        g_quit = true;
    }).detach();

    ps2live::RingHeader *ring = nullptr;
    while (!g_quit && !(ring = static_cast<ps2live::RingHeader *>(hl_gslive::ring())))
    {
#if !defined(HL_NO_SDL3)
        SDL_PumpEvents();
#endif
        updatePad();
        std::this_thread::sleep_for(std::chrono::milliseconds(10));
    }
    if (!ring)
        return 0;

    const char *scale = std::getenv("HL_GS_SCALE");
    if (scale)
        g_settings.scale4 = static_cast<int>(std::atof(scale) * 4.0 + 0.5);
    if (const char *wide = std::getenv("HL_ASPECT"))
        g_settings.aspectMilli = std::atoi(wide);
    if (const char *f = std::getenv("HL_FPS_MODE"))
        g_settings.fpsMode = std::atoi(f);
    if (const char *f = std::getenv("HL_FILTER"))
        g_settings.filter = std::atoi(f);
    const float upscale = static_cast<float>(g_settings.scale4) / 4.0f;
    static const std::string gsxRoot = root + "/sistem/gsx", ini = gsxRoot + "/nsun5.ini";
    writeIni(ini, upscale);
    const char *api = std::getenv("HL_GS_API");
    static GsxArgs a;
    a = {ring, native, width, height, gsxRoot.c_str(), ini.c_str(), api ? api : "vulkan", upscale,
         driverDir.c_str(), driverLib.c_str(), libDir.c_str()};
    std::fprintf(stderr, "nsun5: PCSX2's GS, %s, %gx, window %dx%d\n", a.renderer, static_cast<double>(upscale), width, height);
    std::atomic<bool> ended{false};
#if defined(HL_NO_SDL3)
    hl::native_platform::State::instance().setSurfaceInUse(true);
#endif
    std::thread gs([&] {
        pthread_setname_np(pthread_self(), "CPU Thread");
        placeRenderThread();
        const int code = gsxRun(&a);
        std::fprintf(stderr, "nsun5: the GS ended (%d)\n", code);
        if (code != 0 && !driverLib.empty())
            if (FILE *f = std::fopen((root + "/sistem/gs_failed.txt").c_str(), "w"))
            {
                std::fprintf(f, "%s\n", driverDir.c_str());
                std::fclose(f);
            }
        ended = true;
    });

    std::this_thread::sleep_for(std::chrono::milliseconds(300));
    installFaultHandler();
#if defined(HL_NO_SDL3)
    using hl::native_platform::EventType;
    hl::native_platform::State &platform = hl::native_platform::State::instance();
    void *shown = native;
    bool lost = false;
    while (!g_quit && !ended)
    {
        hl::native_platform::Event ev;
        while (platform.pollEvent(ev))
        {
            if (ev.type == EventType::Quit)
            {
                gsxStop();
                std::fflush(nullptr);
                _exit(0);
            }
            if (ev.type == EventType::Background)
            {
                if (!lost)
                    gsxSurfaceDestroyed();
                lost = true;
                shown = nullptr;
                platform.ackSurfaceLost();
            }
            else if (ev.type == EventType::Foreground || ev.type == EventType::Resize)
            {
                int nw = 0, nh = 0;
                void *n = windowHandle(&nw, &nh);
                if (n && (lost || n != shown || nw != g_windowW || nh != g_windowH))
                {
                    gsxSurfaceChanged(n, nw, nh);
                    platform.setSurfaceInUse(true);
                    shown = n;
                    lost = false;
                    g_windowW = nw;
                    g_windowH = nh;
                    applyVideo();
                }
            }
        }
        updatePad();
        std::this_thread::sleep_for(std::chrono::milliseconds(4));
    }
#else
    while (!g_quit && !ended)
    {
        SDL_Event ev;
        while (SDL_PollEvent(&ev))
        {
            if (ev.type == SDL_EVENT_QUIT)
            {
                gsxStop();
                std::fflush(nullptr);
                _exit(0);
            }
            if (ev.type == SDL_EVENT_WILL_ENTER_BACKGROUND)
                gsxSurfaceDestroyed();
            else if (ev.type == SDL_EVENT_DID_ENTER_FOREGROUND || ev.type == SDL_EVENT_WINDOW_PIXEL_SIZE_CHANGED)
            {
                int nw = 0, nh = 0;
                if (void *n = windowHandle(window, &nw, &nh))
                {
                    gsxSurfaceChanged(n, nw, nh);
                    g_windowW = nw;
                    g_windowH = nh;
                    applyVideo();
                }
            }
        }
        updatePad();
        std::this_thread::sleep_for(std::chrono::milliseconds(4));
    }
#endif
    gsxStop();
    if (gs.joinable())
        gs.join();
    std::fprintf(stderr, "nsun5: leaving\n");
    std::fflush(nullptr);
    _exit(0);
}
