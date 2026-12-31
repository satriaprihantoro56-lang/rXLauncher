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

extern "C" int hl_nsun5_main(int argc, char *argv[]);

namespace
{
    JavaVM *g_vm = nullptr;
    jclass g_bridge = nullptr;
    jmethodID g_showFatal = nullptr;
    std::atomic<bool> g_started{false};

    void releaseWindow(void *w) { ANativeWindow_release(static_cast<ANativeWindow *>(w)); }
}

namespace hl::native_platform
{
    void showError(const char *message)
    {
        const char *text = message ? message : "(null)";
        __android_log_print(ANDROID_LOG_ERROR, "nsun5", "%s", text);
        std::fprintf(stderr, "nsun5: ERROR: %s\n", text);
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
        if (jclass local = env->FindClass("nsun5/port/engine/NativePlatformBridge"))
        {
            g_bridge = static_cast<jclass>(env->NewGlobalRef(local));
            g_showFatal = env->GetStaticMethodID(g_bridge, "showFatal", "(Ljava/lang/String;)V");
            env->DeleteLocalRef(local);
        }
        if (env->ExceptionCheck())
            env->ExceptionClear();
        return JNI_VERSION_1_6;
    }

    JNIEXPORT void JNICALL Java_nsun5_port_engine_NativePlatformBridge_nativeSurfaceChanged(
        JNIEnv *env, jclass, jobject surface, jint width, jint height)
    {
        ANativeWindow *nw = surface ? ANativeWindow_fromSurface(env, surface) : nullptr;
        hl::native_platform::State::instance().setWindow(nw, static_cast<int>(width), static_cast<int>(height), &releaseWindow);
    }

    JNIEXPORT void JNICALL Java_nsun5_port_engine_NativePlatformBridge_nativeSurfaceDestroyed(JNIEnv *, jclass)
    {
        if (!hl::native_platform::State::instance().surfaceLost(1500))
            __android_log_print(ANDROID_LOG_WARN, "nsun5", "surfaceDestroyed: the engine did not let go of the surface in time");
    }

    JNIEXPORT void JNICALL Java_nsun5_port_engine_NativePlatformBridge_nativeLifecycle(JNIEnv *, jclass, jint code)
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

    JNIEXPORT jboolean JNICALL Java_nsun5_port_engine_NativePlatformBridge_nativeStart(JNIEnv *env, jclass, jobjectArray args)
    {
        if (g_started.exchange(true))
            return JNI_FALSE;
        auto *argv = new std::vector<std::string>();
        argv->push_back("nsun5");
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
            pthread_setname_np(pthread_self(), "nsun5-main");
            JNIEnv *env = nullptr;
            const bool attached = g_vm && g_vm->AttachCurrentThread(&env, nullptr) == JNI_OK;
            std::vector<char *> ptrs;
            for (auto &s : *argv)
                ptrs.push_back(s.data());
            ptrs.push_back(nullptr);
            const int code = hl_nsun5_main(static_cast<int>(argv->size()), ptrs.data());
            __android_log_print(ANDROID_LOG_INFO, "nsun5", "the engine's main returned %d", code);
            if (attached)
                g_vm->DetachCurrentThread();
            delete argv;
        }).detach();
        return JNI_TRUE;
    }
}
#else
namespace hl::native_platform
{
    void showError(const char *message) { std::fprintf(stderr, "nsun5: ERROR: %s\n", message ? message : "(null)"); }
}
#endif
