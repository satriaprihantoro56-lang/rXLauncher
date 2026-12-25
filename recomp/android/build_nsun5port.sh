#!/usr/bin/env bash
set -euo pipefail

here=$(cd "$(dirname "$0")/../.." && pwd)
B="$here/build"

NDK="${ANDROID_NDK_HOME:-${NDK:-$HOME/Android/Sdk/ndk/29.0.14206865}}"
PS2R="${PS2R:-$B/PS2Recomp}"
FFMPEG="${FFMPEG:-$B/deps/ffmpeg}"
ARMSX2="${ARMSX2:-$B/deps/ARMSX2}"
NOMINUM="${HL_NOMINUM_DIR:-$B/deps/Nominum-Render}"
V80="${HL_V80:-0}"
MARCH="armv8.2-a"
OUT="$B/android-nsun5port"
LIB_NAME="libnsun5port.so"

if [ "$V80" = "1" ]; then
    MARCH="armv8-a"
    OUT="$B/android-nsun5port-v80"
    LIB_NAME="libnsun5port_v80.so"
fi

missing=0
for check_path in \
    "$NDK/build/cmake/android.toolchain.cmake" \
    "$PS2R/ps2xRuntime/src/runner" \
    "$FFMPEG/lib/libavcodec.a" \
    "$ARMSX2/pcsx2/SPU2" \
    "$NOMINUM/core/vif1.cpp"; do
    if [ ! -e "$check_path" ]; then
        echo "MISSING: $check_path" >&2
        missing=1
    fi
done
if [ "$missing" = "1" ]; then
    echo "ERROR: Cannot build unified libnsun5port.so because engine dependencies above are missing." >&2
    exit 1
fi

echo "=== Preparing rr-engine (DiligentCore Vulkan) ==="
bash "$here/tools/rr_engine.sh"

GLSLC="$NDK/shader-tools/linux-x86_64/glslc"
SPV_HDR="$here/recomp/android/gsown/hlgs_shaders_spv.h"
if [ -x "$GLSLC" ]; then
    echo "=== Compiling standalone Vulkan shaders -> hlgs_shaders_spv.h ==="
    mkdir -p "$OUT/shaders"
    "$GLSLC" -O "$here/recomp/android/gsown/shaders/gs_tfx.vert" -o "$OUT/shaders/gs_tfx.vert.spv"
    "$GLSLC" -O "$here/recomp/android/gsown/shaders/gs_tfx.frag" -o "$OUT/shaders/gs_tfx.frag.spv"
    "$GLSLC" -O "$here/recomp/android/gsown/shaders/post.vert" -o "$OUT/shaders/post.vert.spv"
    "$GLSLC" -O "$here/recomp/android/gsown/shaders/post.frag" -o "$OUT/shaders/post.frag.spv"
    python3 - "$OUT/shaders/gs_tfx.vert.spv" "$OUT/shaders/gs_tfx.frag.spv" "$OUT/shaders/post.vert.spv" "$OUT/shaders/post.frag.spv" "$SPV_HDR" << 'PYEOF'
import struct, sys
from pathlib import Path

def emit(name, path):
    data = Path(path).read_bytes()
    words = struct.unpack(f"<{len(data)//4}I", data)
    lines = [f"static constexpr uint32_t {name}Words = {len(words)}u;",
             f"static constexpr uint32_t {name}[{len(words)}] = {{"]
    for i in range(0, len(words), 8):
        chunk = ", ".join(f"0x{w:08x}u" for w in words[i:i+8])
        lines.append(f"    {chunk},")
    lines.append("};")
    return "\n".join(lines)

out = "#pragma once\n#include <cstdint>\n\n"
out += emit("kGsTfxVertSpv", sys.argv[1]) + "\n\n"
out += emit("kGsTfxFragSpv", sys.argv[2]) + "\n\n"
out += emit("kPostVertSpv", sys.argv[3]) + "\n\n"
out += emit("kPostFragSpv", sys.argv[4]) + "\n"
Path(sys.argv[5]).write_text(out)
PYEOF
else
    echo "WARN: glslc not found at $GLSLC; hlgs_vk_backend will load .spv from disk" >&2
fi

echo "=== Configuring unified libnsun5port.so ($MARCH) ==="
cmake -S "$here/recomp/android" -B "$OUT" -G Ninja \
    -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a \
    -DANDROID_PLATFORM=android-29 \
    -DANDROID_STL=c++_static \
    -DNSUN5_MARCH="$MARCH" \
    -DHL_NO_SDL3=ON \
    -DHL_EMBED_GSOWN=ON \
    -DHL_GSOWN=ON \
    -DHL_GSOWN_EMBEDDED=ON \
    -DHL_GSOWN_RR=ON \
    -DHL_GSOWN_RR_DILIGENT=ON \
    -DDILIGENT_NO_OPENGL=ON \
    -DHL_GSOWN_VULKAN=ON \
    -DHL_GSOWN_SHARED=OFF \
    -DHL_NATIVE_EMBED_GSOWN=ON \
    -DPS2R="$PS2R" \
    -DFFMPEG="$FFMPEG" \
    -DARMSX2="$ARMSX2" \
    -DHL_NOMINUM_DIR="$NOMINUM" \
    -DHL_ADRENOTOOLS="${ADRENOTOOLS:-}"

echo "=== Building target nsun5 -> $LIB_NAME ==="
cmake --build "$OUT" --target nsun5 -j"${JOBS:-$(nproc)}"

JNI_DIR="$here/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$JNI_DIR"
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded -o "$JNI_DIR/$LIB_NAME" "$OUT/libnsun5port.so"
echo "Built unified library: $JNI_DIR/$LIB_NAME"
ls -lh "$JNI_DIR/$LIB_NAME"
