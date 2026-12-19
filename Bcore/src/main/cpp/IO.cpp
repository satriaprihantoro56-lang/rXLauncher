#include <jni.h>
#include <android/log.h>
#include <string>
#include <string.h>
#include <mutex>
#include <unistd.h>
#include "IO.h"
#include "Hook/ProcHider.h"
#include "Hook/SignatureBypass.h"

#define TAG "BcoreIO"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)

static void initializeAll(JNIEnv* env, const char* apkPath, const char* pkgName) {
    // ProcHider inline-hooks libc open/read/close/stat/fopen/dl_iterate_phdr.
    // Heavy native games (GTA/RDR/Unity/UE) can end up on a black screen with
    // these hooks, so it is OFF by default. Create an empty file named
    // "proc_hider_on" in the virtual root to enable it for anti-detection.
    if (access("/storage/emulated/0/rXLauncher/proc_hider_on", F_OK) == 0) {
        ProcHider::init();
        ProcHider::addHiddenPattern("/data/data/com.rxlabs.app/");
        ProcHider::addHiddenPattern("libblackbox.so");
        ProcHider::setFakeProcessName(pkgName);
        ProcHider::setFakeCmdline(pkgName);
        LOGI("ProcHider enabled");
    } else {
        LOGI("ProcHider disabled (default)");
    }

    SignatureBypass::setOriginalApkPath(apkPath);
    SignatureBypass::init(env);
}

extern "C" JNIEXPORT void JNICALL
Java_top_niunaijun_blackbox_NativeHookBridge_nativeInit(
        JNIEnv* env, jclass, jstring jApkPath, jstring jPkgName) {

    const char* apkPath = env->GetStringUTFChars(jApkPath, nullptr);
    const char* pkgName = env->GetStringUTFChars(jPkgName, nullptr);

    initializeAll(env, apkPath, pkgName);

    env->ReleaseStringUTFChars(jApkPath, apkPath);
    env->ReleaseStringUTFChars(jPkgName, pkgName);
}


// ---------------------------------------------------------------------------
// class IO (declared in IO.h)
// ---------------------------------------------------------------------------
static std::list<IO::RelocateInfo> g_relocateRules;
static std::mutex g_relocateMutex;

void IO::init(JNIEnv *env) {
    // Native hooks (UnixFileSystemHook, FileSystemHook, ...) are installed by
    // nativeHook() in BoxCore.cpp; nothing else to set up here.
    LOGI("IO initialized");
}

void IO::addRule(const char *targetPath, const char *relocatePath) {
    if (!targetPath || !relocatePath) return;
    std::lock_guard<std::mutex> lock(g_relocateMutex);
    for (auto &r : g_relocateRules) {
        if (strcmp(r.targetPath, targetPath) == 0) return;
    }
    RelocateInfo info;
    info.targetPath = strdup(targetPath);
    info.relocatePath = strdup(relocatePath);
    g_relocateRules.push_back(info);
}

const char *IO::redirectPath(const char *__path) {
    if (!__path) return __path;
    static thread_local std::string result;
    std::lock_guard<std::mutex> lock(g_relocateMutex);
    for (auto &r : g_relocateRules) {
        size_t tlen = strlen(r.targetPath);
        if (tlen > 0 && strncmp(__path, r.targetPath, tlen) == 0) {
            result.assign(r.relocatePath);
            result.append(__path + tlen);
            return result.c_str();
        }
    }
    return __path;
}

jstring IO::redirectPath(JNIEnv *env, jstring path) {
    if (!path) return path;
    jstring r = BoxCore::redirectPathString(env, path);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return path;
    }
    return r ? r : path;
}

jobject IO::redirectPath(JNIEnv *env, jobject path) {
    if (!path) return path;
    jobject r = BoxCore::redirectPathFile(env, path);
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return path;
    }
    return r ? r : path;
}
