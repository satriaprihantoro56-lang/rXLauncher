#include <jni.h>
#include <android/log.h>
#include "Hook/ProcHider.h"
#include "Hook/SignatureBypass.h"

#define TAG "BcoreIO"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)

static void initializeAll(JNIEnv* env, const char* apkPath, const char* pkgName) {
    ProcHider::init();
    ProcHider::addHiddenPattern("/data/data/com.rxlabs.app/");
    ProcHider::addHiddenPattern("libblackbox.so");
    ProcHider::setFakeProcessName(pkgName);
    ProcHider::setFakeCmdline(pkgName);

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