#pragma once
#include <string>
#include <vector>
#include <cstdint>
#include <jni.h>

namespace SignatureBypass {

void init(JNIEnv* env);
void setOriginalApkPath(const std::string& path);

}