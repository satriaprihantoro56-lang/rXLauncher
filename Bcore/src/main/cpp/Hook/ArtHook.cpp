#include "ArtHook.h"
#include "ArtOffsets.h"
#include <android/log.h>
#include <pthread.h>
#include <unordered_map>
#include <string>
#include <cstring>

#define TAG "ArtHook"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace ArtHook {

struct HookRecord {
    void* artMethod;
    uintptr_t originalEntry;
    uintptr_t replacementEntry;
};

static std::unordered_map<void*, HookRecord> g_hooks;
static pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;

bool hookMethodById(JNIEnv* env, jmethodID methodId,
                    HookFn replacement, void** original) {
    if (!env || !methodId || !replacement) return false;

    uintptr_t rawId = reinterpret_cast<uintptr_t>(methodId);
    if ((rawId & 1u) != 0u || rawId < 0x10000u) {
        LOGE("Opaque or invalid jmethodID %p, skipping ArtMethod hook", methodId);
        return false;
    }

#ifndef ARTHOOK_ENABLE_ENTRYPOINT_PATCH
    // Disabled on purpose. Patching the ArtMethod entry point is unsafe here:
    //  1) ArtOffsets uses offset 16 for the entry point, but on 64-bit ART offset 16
    //     is data_ (JNI entry / ProfilingInfo*); entry_point_from_quick_compiled_code_
    //     is at offset 24. Writing offset 16 corrupts the method.
    //  2) Quick entry points are called with ArtMethod* in x0, not (JNIEnv*, jobject, ...),
    //     so the JNI-style replacements in SignatureBypass would crash when invoked.
    // Signature spoofing is handled by the Java-layer PackageManager proxies instead.
    LOGI("ArtMethod entry-point patch disabled, skipping hook for %p", methodId);
    (void)replacement; (void)original;
    return false;
#endif
    void* artMethod = (void*)methodId;

    pthread_mutex_lock(&g_lock);
    auto it = g_hooks.find(artMethod);
    if (it != g_hooks.end()) {
        if (original) *original = (void*)it->second.originalEntry;
        pthread_mutex_unlock(&g_lock);
        return true;
    }

    uintptr_t origEntry = ArtOffsets::getEntryPoint(artMethod);
    if (origEntry == 0) {
        pthread_mutex_unlock(&g_lock);
        LOGE("Original entry point null for %p", artMethod);
        return false;
    }

    HookRecord rec;
    rec.artMethod = artMethod;
    rec.originalEntry = origEntry;
    rec.replacementEntry = (uintptr_t)replacement;

    g_hooks[artMethod] = rec;
    ArtOffsets::setEntryPoint(artMethod, (uintptr_t)replacement);

    if (original) *original = (void*)origEntry;
    pthread_mutex_unlock(&g_lock);

    LOGI("Hooked ArtMethod %p orig=%p new=%p", artMethod, (void*)origEntry, replacement);
    return true;
}

bool hookMethod(JNIEnv* env, jclass clazz, const char* methodName,
                const char* signature, HookFn replacement, void** original) {
    if (!env || !clazz || !methodName || !signature || !replacement) return false;

    jmethodID mid = env->GetMethodID(clazz, methodName, signature);
    if (!mid) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        mid = env->GetStaticMethodID(clazz, methodName, signature);
        if (!mid) {
            if (env->ExceptionCheck()) env->ExceptionClear();
            LOGE("Method not found: %s%s", methodName, signature);
            return false;
        }
    }

    return hookMethodById(env, mid, replacement, original);
}

void unhookMethod(JNIEnv* env, jclass clazz, const char* methodName,
                  const char* signature) {
    if (!env || !clazz || !methodName || !signature) return;

    jmethodID mid = env->GetMethodID(clazz, methodName, signature);
    if (!mid) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        mid = env->GetStaticMethodID(clazz, methodName, signature);
        if (!mid) {
            if (env->ExceptionCheck()) env->ExceptionClear();
            return;
        }
    }

    void* artMethod = (void*)mid;

    pthread_mutex_lock(&g_lock);
    auto it = g_hooks.find(artMethod);
    if (it != g_hooks.end()) {
        ArtOffsets::setEntryPoint(artMethod, it->second.originalEntry);
        g_hooks.erase(it);
    }
    pthread_mutex_unlock(&g_lock);
}

bool isHooked(JNIEnv* env, jclass clazz, const char* methodName,
              const char* signature) {
    if (!env || !clazz || !methodName || !signature) return false;

    jmethodID mid = env->GetMethodID(clazz, methodName, signature);
    if (!mid) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return false;
    }

    pthread_mutex_lock(&g_lock);
    bool found = g_hooks.find((void*)mid) != g_hooks.end();
    pthread_mutex_unlock(&g_lock);
    return found;
}

}