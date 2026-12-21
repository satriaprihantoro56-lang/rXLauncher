// hl_android_native.cpp — JNI side of NativePlatformBridge.kt (com.dfdx047.hiddenleaf.engine), the replacement of
// SDLActivity/libSDL3.so for Hidden Leaf. Built into libun5.so when CMake has -DHL_NO_SDL3=ON.
#include "hl_android_native.h"

#include <atomic>
#include <string>
#include <thread>
#include <vector>

#if defined(__ANDROID__)
#include <android/log.h>
#include <android/native_window_jni.h>
#include <jni.h>
#include <pthread.h>

// The engine's entry (un5_main.cpp): what SDL_main was.
extern "C" int hl_un5_main(int argc, char *argv[]);

namespace
{
    JavaVM *g_vm = nullptr;
    jclass g_bridge = nullptr; // global reference: threads of the engine cannot look the class up themselves
    jmethodID g_showFatal = nullptr;
    std::atomic<bool> g_started{false};

    void releaseWindow(void *w) { ANativeWindow_release(static_cast<ANativeWindow *>(w)); }
}

namespace hl::native_platform
{
    void showError(const char *message)
    {
        const char *text = message ? message : "(null)";
        __android_log_print(ANDROID_LOG_ERROR, "un5", "%s", text);
        std::fprintf(stderr, "un5: ERROR: %s\n", text);
        if (!g_vm || !g_bridge || !g_showFatal)
            return;
        JNIEnv *env = nullptr;
        bool attached = false;
        if (g_vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK)
        {
            if (g_vm->AttachCurrentThread(&env, nullptr) != JNI_OK)
                return;
            attached = true;
        }
        if (jstring s = env->NewStringUTF(text))
        {
            env->CallStaticVoidMethod(g_bridge, g_showFatal, s);
            env->DeleteLocalRef(s);
        }
        if (env->ExceptionCheck())
            env->ExceptionClear();
        if (attached)
            g_vm->DetachCurrentThread();
    }
}

extern "C"
{
    JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *)
    {
        g_vm = vm;
        JNIEnv *env = nullptr;
        if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK)
            return JNI_ERR;
        if (jclass local = env->FindClass("com/dfdx047/hiddenleaf/engine/NativePlatformBridge"))
        {
            g_bridge = static_cast<jclass>(env->NewGlobalRef(local));
            g_showFatal = env->GetStaticMethodID(g_bridge, "showFatal", "(Ljava/lang/String;)V");
            env->DeleteLocalRef(local);
        }
        if (env->ExceptionCheck())
            env->ExceptionClear(); // (a build without the Kotlin side still loads: the dialog falls back to the log)
        return JNI_VERSION_1_6;
    }

    // The surface of the game's SurfaceView, new or resized (UI thread).
    JNIEXPORT void JNICALL Java_com_dfdx047_hiddenleaf_engine_NativePlatformBridge_nativeSurfaceChanged(
        JNIEnv *env, jclass, jobject surface, jint width, jint height)
    {
        ANativeWindow *nw = surface ? ANativeWindow_fromSurface(env, surface) : nullptr;
        hl::native_platform::State::instance().setWindow(nw, static_cast<int>(width), static_cast<int>(height), &releaseWindow);
    }

    // surfaceDestroyed (UI thread): returns once the engine has let go of the surface.
    JNIEXPORT void JNICALL Java_com_dfdx047_hiddenleaf_engine_NativePlatformBridge_nativeSurfaceDestroyed(JNIEnv *, jclass)
    {
        if (!hl::native_platform::State::instance().surfaceLost(1500))
            __android_log_print(ANDROID_LOG_WARN, "un5", "surfaceDestroyed: the engine did not let go of the surface in time");
    }

    // 1 quit (the activity finishes), 2 background (onPause), 3 foreground (onResume).
    JNIEXPORT void JNICALL Java_com_dfdx047_hiddenleaf_engine_NativePlatformBridge_nativeLifecycle(JNIEnv *, jclass, jint code)
    {
        using ET = hl::native_platform::EventType;
        ET ev = ET::None;
        if (code == 1)
            ev = ET::Quit;
        else if (code == 2)
            ev = ET::Background;
        else if (code == 3)
            ev = ET::Foreground;
        if (ev != ET::None)
            hl::native_platform::State::instance().pushEvent(ev);
    }

    // Starts the engine on a thread of its own, with the arguments SDL_main had (game folder, native libraries, GPU driver
    // folder and file, ISO). Once only: a second call (a stale start) is ignored.
    JNIEXPORT jboolean JNICALL Java_com_dfdx047_hiddenleaf_engine_NativePlatformBridge_nativeStart(JNIEnv *env, jclass, jobjectArray args)
    {
        if (g_started.exchange(true))
            return JNI_FALSE;
        auto *argv = new std::vector<std::string>();
        argv->push_back("un5");
        const jsize n = args ? env->GetArrayLength(args) : 0;
        for (jsize i = 0; i < n; ++i)
        {
            auto s = static_cast<jstring>(env->GetObjectArrayElement(args, i));
            const char *c = s ? env->GetStringUTFChars(s, nullptr) : nullptr;
            argv->push_back(c ? c : "");
            if (c)
                env->ReleaseStringUTFChars(s, c);
            if (s)
                env->DeleteLocalRef(s);
        }
        std::thread([argv] {
            pthread_setname_np(pthread_self(), "un5-main");
            JNIEnv *env = nullptr;
            const bool attached = g_vm && g_vm->AttachCurrentThread(&env, nullptr) == JNI_OK;
            std::vector<char *> ptrs;
            for (auto &s : *argv)
                ptrs.push_back(s.data());
            ptrs.push_back(nullptr);
            const int code = hl_un5_main(static_cast<int>(argv->size()), ptrs.data());
            __android_log_print(ANDROID_LOG_INFO, "un5", "the engine's main returned %d", code);
            if (attached)
                g_vm->DetachCurrentThread();
            delete argv;
        }).detach();
        return JNI_TRUE;
    }
} // extern "C"
#else
namespace hl::native_platform
{
    void showError(const char *message) { std::fprintf(stderr, "hiddenleaf: ERROR: %s\n", message ? message : "(null)"); }
}
#endif
