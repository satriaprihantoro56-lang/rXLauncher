#include "SignatureBypass.h"
#include "ArtHook.h"
#include <android/log.h>
#include <jni.h>
#include <pthread.h>
#include <string.h>
#include <fcntl.h>
#include <unistd.h>
#include <stdarg.h>
#include <sys/stat.h>
#include <unordered_map>
#include <unordered_set>
#include <vector>
#include <string>
#include <dobby.h>
#include <dlfcn.h>

#define TAG "SigBypass"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace SignatureBypass {

static std::string g_origApkPath;
static std::vector<uint8_t> g_cachedSig;
static pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;

static int (*orig_openat)(int, const char*, int, ...) = nullptr;
static int (*orig_open)(const char*, int, ...) = nullptr;
static int (*orig_stat)(const char*, struct stat*) = nullptr;
static int (*orig_access)(const char*, int) = nullptr;

static void* g_origGetPackageInfo = nullptr;
static void* g_origGetPackageInfo2 = nullptr;
static void* g_origGetPackageInfoAsUser = nullptr;
static void* g_origGetPackageArchiveInfo = nullptr;

void setOriginalApkPath(const std::string& path) {
    pthread_mutex_lock(&g_lock);
    g_origApkPath = path;
    pthread_mutex_unlock(&g_lock);
}

static std::vector<uint8_t> extractSignatureFromApk(const char* apkPath) {
    std::vector<uint8_t> result;
    if (!apkPath || !apkPath[0]) return result;

    FILE* f = fopen(apkPath, "rb");
    if (!f) return result;

    fseek(f, 0, SEEK_END);
    long size = ftell(f);
    fseek(f, 0, SEEK_SET);
    if (size <= 0 || size > 512 * 1024 * 1024) {
        fclose(f);
        return result;
    }

    std::vector<uint8_t> data((size_t)size);
    if (fread(data.data(), 1, (size_t)size, f) != (size_t)size) {
        fclose(f);
        return result;
    }
    fclose(f);

    const uint8_t eocdSig[4] = {0x50, 0x4B, 0x05, 0x06};
    size_t eocdPos = 0;
    bool foundEocd = false;
    size_t searchStart = data.size() > 65557 ? data.size() - 65557 : 0;
    if (data.size() < 22) return result;
    for (size_t i = data.size() - 3; i-- > searchStart;) {
        if (memcmp(&data[i], eocdSig, 4) == 0) {
            eocdPos = i;
            foundEocd = true;
            break;
        }
    }
    if (!foundEocd) return result;

    uint32_t cdOffset = *(uint32_t*)&data[eocdPos + 16];
    uint32_t cdSize = *(uint32_t*)&data[eocdPos + 12];
    if ((size_t)cdOffset + cdSize > data.size()) return result;

    size_t pos = cdOffset;
    size_t cdEnd = cdOffset + cdSize;

    while (pos + 46 <= cdEnd) {
        if (memcmp(&data[pos], "PK\x01\x02", 4) != 0) break;

        uint16_t nameLen = *(uint16_t*)&data[pos + 28];
        uint16_t extraLen = *(uint16_t*)&data[pos + 30];
        uint16_t commentLen = *(uint16_t*)&data[pos + 32];
        uint32_t localOffset = *(uint32_t*)&data[pos + 42];

        std::string name((char*)&data[pos + 46], nameLen);

        if (name.size() > 4 &&
            name.compare(0, 9, "META-INF/") == 0 &&
            (name.substr(name.size() - 4) == ".RSA" ||
             name.substr(name.size() - 4) == ".DSA" ||
             name.substr(name.size() - 4) == ".EC")) {

            if ((size_t)localOffset + 30 <= data.size() &&
                memcmp(&data[localOffset], "PK\x03\x04", 4) == 0) {

                uint16_t lNameLen = *(uint16_t*)&data[localOffset + 26];
                uint16_t lExtraLen = *(uint16_t*)&data[localOffset + 28];
                uint32_t uncompSize = *(uint32_t*)&data[localOffset + 22];
                uint16_t method = *(uint16_t*)&data[localOffset + 8];

                if (method == 0) {
                    size_t dataStart = localOffset + 30 + lNameLen + lExtraLen;
                    if (dataStart + uncompSize <= data.size()) {
                        result.assign(data.begin() + dataStart,
                                      data.begin() + dataStart + uncompSize);
                        return result;
                    }
                }
            }
        }

        pos += 46 + nameLen + extraLen + commentLen;
    }

    return result;
}

static std::vector<uint8_t> getCurrentSignature() {
    pthread_mutex_lock(&g_lock);
    if (!g_cachedSig.empty()) {
        std::vector<uint8_t> copy = g_cachedSig;
        pthread_mutex_unlock(&g_lock);
        return copy;
    }
    std::string apkPath = g_origApkPath;
    pthread_mutex_unlock(&g_lock);

    if (!apkPath.empty()) {
        auto sig = extractSignatureFromApk(apkPath.c_str());
        if (!sig.empty()) {
            pthread_mutex_lock(&g_lock);
            g_cachedSig = sig;
            pthread_mutex_unlock(&g_lock);
            return sig;
        }
    }
    return {};
}

static bool isApkPath(const char* pathname) {
    if (!pathname) return false;
    return strstr(pathname, ".apk") != nullptr;
}

static const char* getRedirectApkPath() {
    pthread_mutex_lock(&g_lock);
    static thread_local std::string tmp;
    tmp = g_origApkPath;
    pthread_mutex_unlock(&g_lock);
    return tmp.c_str();
}

static int hooked_openat(int dirfd, const char* pathname, int flags, ...) {
    mode_t mode = 0;
    if (flags & O_CREAT) {
        va_list args;
        va_start(args, flags);
        mode = va_arg(args, mode_t);
        va_end(args);
    }
    if (isApkPath(pathname)) {
        const char* redirect = getRedirectApkPath();
        if (redirect && redirect[0]) {
            int fd = orig_openat(dirfd, redirect, flags, mode);
            if (fd >= 0) return fd;
        }
    }
    return orig_openat(dirfd, pathname, flags, mode);
}

static int hooked_open(const char* pathname, int flags, ...) {
    mode_t mode = 0;
    if (flags & O_CREAT) {
        va_list args;
        va_start(args, flags);
        mode = va_arg(args, mode_t);
        va_end(args);
    }
    if (isApkPath(pathname)) {
        const char* redirect = getRedirectApkPath();
        if (redirect && redirect[0]) {
            int fd = orig_open(redirect, flags, mode);
            if (fd >= 0) return fd;
        }
    }
    return orig_open(pathname, flags, mode);
}

static int hooked_stat(const char* pathname, struct stat* st) {
    if (isApkPath(pathname)) {
        const char* redirect = getRedirectApkPath();
        if (redirect && redirect[0]) {
            return orig_stat(redirect, st);
        }
    }
    return orig_stat(pathname, st);
}

static int hooked_access(const char* pathname, int mode) {
    if (isApkPath(pathname)) {
        const char* redirect = getRedirectApkPath();
        if (redirect && redirect[0]) {
            return orig_access(redirect, mode);
        }
    }
    return orig_access(pathname, mode);
}

static jobjectArray buildSignatureArray(JNIEnv* env) {
    auto sig = getCurrentSignature();
    if (sig.empty()) return nullptr;

    jclass sigClass = env->FindClass("android/content/pm/Signature");
    if (!sigClass) return nullptr;

    jmethodID ctor = env->GetMethodID(sigClass, "<init>", "([B)V");
    if (!ctor) {
        env->DeleteLocalRef(sigClass);
        return nullptr;
    }

    jbyteArray bytes = env->NewByteArray((jsize)sig.size());
    if (!bytes) {
        env->DeleteLocalRef(sigClass);
        return nullptr;
    }
    env->SetByteArrayRegion(bytes, 0, (jsize)sig.size(), (const jbyte*)sig.data());

    jobject sigObj = env->NewObject(sigClass, ctor, bytes);
    env->DeleteLocalRef(bytes);

    jobjectArray arr = env->NewObjectArray(1, sigClass, sigObj);
    env->DeleteLocalRef(sigObj);
    env->DeleteLocalRef(sigClass);
    return arr;
}

static void patchPackageInfo(JNIEnv* env, jobject pkgInfo) {
    if (!pkgInfo) return;

    jclass infoClass = env->GetObjectClass(pkgInfo);

    jobjectArray sigs = buildSignatureArray(env);
    if (sigs) {
        jfieldID sigField = env->GetFieldID(infoClass, "signatures",
                                            "[Landroid/content/pm/Signature;");
        if (sigField) env->SetObjectField(pkgInfo, sigField, sigs);

        jfieldID signingInfoField = env->GetFieldID(infoClass, "signingInfo",
                                                    "Landroid/content/pm/SigningInfo;");
        if (signingInfoField) {
            jobject si = env->GetObjectField(pkgInfo, signingInfoField);
            if (si) {
                jclass siClass = env->GetObjectClass(si);
                jfieldID signersField = env->GetFieldID(siClass, "mApkContentsSigners",
                                                        "[Landroid/content/pm/Signature;");
                if (signersField) env->SetObjectField(si, signersField, sigs);
                jfieldID historyField = env->GetFieldID(siClass, "mSigningCertificateHistory",
                                                        "[Landroid/content/pm/Signature;");
                if (historyField) env->SetObjectField(si, historyField, sigs);
                env->DeleteLocalRef(siClass);
                env->DeleteLocalRef(si);
            }
        }

        env->DeleteLocalRef(sigs);
    }

    env->DeleteLocalRef(infoClass);
}

static jobject hooked_getPackageInfoObj(JNIEnv* env, jobject thiz,
                                        jstring packageName, jint flags) {
    if (!g_origGetPackageInfo) return nullptr;
    using Fn = jobject(*)(JNIEnv*, jobject, jstring, jint);
    jobject ret = ((Fn)g_origGetPackageInfo)(env, thiz, packageName, flags);
    if (ret) patchPackageInfo(env, ret);
    return ret;
}

static jobject hooked_getPackageInfoObj2(JNIEnv* env, jobject thiz,
                                         jstring packageName, jint flags, jint userId) {
    if (!g_origGetPackageInfo2) return nullptr;
    using Fn = jobject(*)(JNIEnv*, jobject, jstring, jint, jint);
    jobject ret = ((Fn)g_origGetPackageInfo2)(env, thiz, packageName, flags, userId);
    if (ret) patchPackageInfo(env, ret);
    return ret;
}

static jobject hooked_getPackageInfoAsUser(JNIEnv* env, jobject thiz,
                                           jstring packageName, jint flags, jint userId) {
    if (!g_origGetPackageInfoAsUser) return nullptr;
    using Fn = jobject(*)(JNIEnv*, jobject, jstring, jint, jint);
    jobject ret = ((Fn)g_origGetPackageInfoAsUser)(env, thiz, packageName, flags, userId);
    if (ret) patchPackageInfo(env, ret);
    return ret;
}

static jobject hooked_getPackageArchiveInfo(JNIEnv* env, jclass thiz,
                                            jstring archiveFilePath, jint flags) {
    if (!g_origGetPackageArchiveInfo) return nullptr;
    using Fn = jobject(*)(JNIEnv*, jclass, jstring, jint);
    jobject ret = ((Fn)g_origGetPackageArchiveInfo)(env, thiz, archiveFilePath, flags);
    if (ret) patchPackageInfo(env, ret);
    return ret;
}

static void hookJavaMethods(JNIEnv* env) {
#ifndef ARTHOOK_ENABLE_ENTRYPOINT_PATCH
    // ArtMethod entry-point patching is intentionally disabled in ArtHook.cpp.
    // Signature spoofing is handled by Java-layer PackageManager proxies.
    (void)env;
    (void)hooked_getPackageInfoObj;
    (void)hooked_getPackageInfoObj2;
    (void)hooked_getPackageInfoAsUser;
    (void)hooked_getPackageArchiveInfo;
    LOGI("Java ArtHook skipped (disabled in ArtHook); using Java PM proxies");
    return;
#endif
    if (!env) return;

    jclass appPMClass = env->FindClass("android/app/ApplicationPackageManager");
    if (appPMClass) {
        ArtHook::hookMethod(env, appPMClass, "getPackageInfo",
                            "(Ljava/lang/String;I)Landroid/content/pm/PackageInfo;",
                            (void*)hooked_getPackageInfoObj, &g_origGetPackageInfo);
        ArtHook::hookMethod(env, appPMClass, "getPackageInfo",
                            "(Ljava/lang/String;II)Landroid/content/pm/PackageInfo;",
                            (void*)hooked_getPackageInfoObj2, &g_origGetPackageInfo2);
        ArtHook::hookMethod(env, appPMClass, "getPackageInfoAsUser",
                            "(Ljava/lang/String;II)Landroid/content/pm/PackageInfo;",
                            (void*)hooked_getPackageInfoAsUser, &g_origGetPackageInfoAsUser);
        env->DeleteLocalRef(appPMClass);
    }

    jclass pmClass = env->FindClass("android/content/pm/PackageManager");
    if (pmClass) {
        ArtHook::hookMethod(env, pmClass, "getPackageArchiveInfo",
                            "(Ljava/lang/String;I)Landroid/content/pm/PackageInfo;",
                            (void*)hooked_getPackageArchiveInfo, &g_origGetPackageArchiveInfo);
        env->DeleteLocalRef(pmClass);
    }

    LOGI("Java hooks installed");
}

static void hookSym(const char* name, void* replacement, void** orig) {
    void* addr = dlsym(RTLD_DEFAULT, name);
    if (!addr) {
        LOGE("symbol not found, skip hook: %s", name);
        return;
    }
    DobbyHook(addr, replacement, orig);
}

void init(JNIEnv* env) {
    // NOTE: the native open/openat/stat/access redirect hooks below used to be
    // installed here, but ProcHider::init() (called just before this, from
    // IO.cpp::initializeAll) already inline-hooks the very same libc symbols.
    // Re-hooking an already-hooked function address with Dobby corrupts the
    // saved original bytes and crashes (SIGSEGV, fault addr 0x65) the first
    // time the hooked function runs. The APK-signature spoofing itself does
    // not depend on these libc hooks: it works entirely through the ART
    // method hooks installed by hookJavaMethods() below (getPackageInfo /
    // getPackageArchiveInfo). So the libc-level APK path redirect is disabled
    // rather than trying to coordinate two independent inline-hook layers.
    (void)hookSym;
    (void)orig_openat;
    (void)orig_open;
    (void)orig_stat;
    (void)orig_access;

    if (env) hookJavaMethods(env);
    LOGI("SignatureBypass initialized");
}

}