#pragma once
#include <jni.h>
#include <cstdint>

namespace ArtHook {

using HookFn = void*;

bool hookMethod(JNIEnv* env, jclass clazz, const char* methodName,
                const char* signature, HookFn replacement, void** original);

bool hookMethodById(JNIEnv* env, jmethodID methodId,
                    HookFn replacement, void** original);

void unhookMethod(JNIEnv* env, jclass clazz, const char* methodName,
                  const char* signature);

bool isHooked(JNIEnv* env, jclass clazz, const char* methodName,
              const char* signature);

}