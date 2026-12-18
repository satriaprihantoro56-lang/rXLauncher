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

    uintptr_t rawId = (uintptr_t)methodId;
    if ((rawId & 1) != 0 || rawId < 0x10000) {
        LOGE("Refusing to dereference opaque/invalid jmethodID %p (Android 11+ non-pointer ID)", (void*)rawId);
        return false;
    }

    void* artMethod = (void*)rawId;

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

    uintptr_t rawId = (uintptr_t)mid;
    if ((rawId & 1) != 0 || rawId < 0x10000) return;

    void* artMethod = (void*)rawId;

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