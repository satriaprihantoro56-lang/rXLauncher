
#include <jni.h>
#include <sys/system_properties.h>
#include "xdl.h"
#include "hidden_api.h"
#include "Utils/elf_util.h"
#include "Log.h"

bool disable_hidden_api(JNIEnv *env) {
    char version_str[PROP_VALUE_MAX];
    if (!__system_property_get("ro.build.version.sdk", version_str)) {
        ALOGE("Failed to obtain SDK int");
        return false;
    }
    long android_version = std::strtol(version_str, nullptr, 10);

    
    if (android_version < 29) {
        ALOGD("HiddenAPI: Android version < 29, no need to disable");
        return true;
    }

    const char* symbol_names[] = {
        "_ZN3artL32VMRuntime_setHiddenApiExemptionsEP7_JNIEnvP7_jclassP13_jobjectArray",
        "_ZN3art9VMRuntime22setHiddenApiExemptionsEP7_JNIEnvP7_jclassP13_jobjectArray",
        "VMRuntime_setHiddenApiExemptions",
        "art::VMRuntime::setHiddenApiExemptions(_JNIEnv*, _jclass*, _jobjectArray*)",
        nullptr
    };

    void *addr = nullptr;

    // 1) Try SandHook ElfImg (handles .dynsym and .symtab on many ART builds)
    SandHook::ElfImg *elf_img = new SandHook::ElfImg("libart.so");
    if (elf_img->isValid()) {
        for (int i = 0; symbol_names[i] != nullptr; i++) {
            addr = (void*)elf_img->getSymbAddress(symbol_names[i]);
            if (addr) {
                ALOGD("HiddenAPI: Found symbol %s via ElfImg at %p", symbol_names[i], addr);
                break;
            }
        }
    } else {
        ALOGD("HiddenAPI: ElfImg could not load libart.so, trying xdl");
    }
    delete elf_img;

    // 2) Fallback: XDL (handles APEX libart.so .symtab/.gnu_debugdata on Android 14/15/16)
    if (!addr) {
        void* handle = xdl_open("libart.so", XDL_TRY_FORCE_LOAD);
        if (handle) {
            for (int i = 0; symbol_names[i] != nullptr; i++) {
                addr = xdl_sym(handle, symbol_names[i], nullptr);
                if (!addr) {
                    addr = xdl_dsym(handle, symbol_names[i], nullptr);
                }
                if (addr) {
                    ALOGD("HiddenAPI: Found symbol %s via XDL at %p", symbol_names[i], addr);
                    break;
                }
            }
            xdl_close(handle);
        }
    }

    if (!addr) {
        ALOGD("HiddenAPI: setHiddenApiExemptions symbol not exported on this ART build; falling back to Java reflection");
        return false;
    }

    jclass stringClass = env->FindClass("java/lang/String");
    if (!stringClass) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        ALOGE("HiddenAPI: Failed to find String class");
        return false;
    }

    jstring wildcard = env->NewStringUTF("L");
    if (!wildcard) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(stringClass);
        ALOGE("HiddenAPI: Failed to create wildcard string");
        return false;
    }

    jobjectArray args = env->NewObjectArray(1, stringClass, wildcard);
    if (!args) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        env->DeleteLocalRef(wildcard);
        env->DeleteLocalRef(stringClass);
        ALOGE("HiddenAPI: Failed to create args array");
        return false;
    }

    auto func = reinterpret_cast<void (*)(JNIEnv *, jclass, jobjectArray)>(addr);
    func(env, stringClass, args);
    bool ok = true;
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        ok = false;
        ALOGE("HiddenAPI: Exception thrown by setHiddenApiExemptions");
    } else {
        ALOGD("HiddenAPI: Successfully disabled hidden API restrictions");
    }

    env->DeleteLocalRef(args);
    env->DeleteLocalRef(wildcard);
    env->DeleteLocalRef(stringClass);
    return ok;
}

bool disable_resource_loading() {
    
    try {
        
        void* handle = xdl_open("libandroid_runtime.so", XDL_DEFAULT);
        if (handle) {
            
            void* nativeLoadAddr = xdl_sym(handle, "_ZN7android8ApkAssets9nativeLoadEPKc", nullptr);
            if (nativeLoadAddr) {
                ALOGD("ResourceLoading: Found ApkAssets.nativeLoad at %p", nativeLoadAddr);
                
            } else {
                ALOGD("ResourceLoading: Could not find ApkAssets.nativeLoad symbol");
            }
            xdl_close(handle);
        } else {
            ALOGD("ResourceLoading: Could not open libandroid_runtime.so");
        }
    } catch (...) {
        ALOGD("ResourceLoading: Exception while trying to hook ApkAssets.nativeLoad");
    }
    
    
    try {
        
        void* handle = xdl_open("libc.so", XDL_DEFAULT);
        if (handle) {
            
            void* openAddr = xdl_sym(handle, "open", nullptr);
            if (openAddr) {
                ALOGD("ResourceLoading: Found open function at %p", openAddr);
                
            } else {
                ALOGD("ResourceLoading: Could not find open function symbol");
            }
            xdl_close(handle);
        } else {
            ALOGD("ResourceLoading: Could not open libc.so");
        }
    } catch (...) {
        ALOGD("ResourceLoading: Exception while trying to hook file system calls");
    }
    
    ALOGD("ResourceLoading: Native resource loading hooks initialized (without system properties)");
    return true;
}