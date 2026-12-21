#!/usr/bin/env bash
# Build script terpadu untuk libhlgs.so (Android arm64-v8a).
# Pemakaian:
#   # Mode Rumble Racing (default, memakai DiligentCore Vulkan dari build/rr-engine):
#   ANDROID_NDK_HOME=/path/to/ndk bash recomp/android/gsown/build_hlgs.sh
#   # Mode standalone Vulkan (tanpa rr-engine):
#   MODE=standalone ANDROID_NDK_HOME=/path/to/ndk bash recomp/android/gsown/build_hlgs.sh
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../../.." && pwd)
mode="${MODE:-rr}"
out="${OUT_DIR:-$here/build-android-$mode}"
abi="${ABI:-arm64-v8a}"
api="${API:-28}"

if [[ -z "${ANDROID_NDK_HOME:-}" ]]; then
    echo "ERROR: ANDROID_NDK_HOME belum diset." >&2
    exit 1
fi

toolchain="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake"
if [[ ! -f "$toolchain" ]]; then
    echo "ERROR: tidak menemukan $toolchain" >&2
    exit 1
fi

cmake_extra=()
if [[ "$mode" == "rr" ]]; then
    echo "=== Menyiapkan build/rr-engine lewat tools/rr_engine.sh ==="
    bash "$root/tools/rr_engine.sh"
    python3 -c '
p = "'"$root"'/build/rr-engine/ps2xRuntime/cmake/DiligentGS.cmake"
rr = "'"$root"'/build/rr-engine/ps2xRuntime"
t = open(p).read()
t = t.replace("${CMAKE_CURRENT_SOURCE_DIR}/cmake/", rr + "/cmake/")
t = t.replace("${CMAKE_CURRENT_SOURCE_DIR}/include", rr + "/include")
t = t.replace(" src/lib/gs/gs_diligent_device.cpp", " " + rr + "/src/lib/gs/gs_diligent_device.cpp")
open(p, "w").write(t)
'
    cmake_extra+=(-DHL_GSOWN_RR=ON -DHL_GSOWN_RR_DILIGENT=ON -DHL_GSOWN_VULKAN=OFF -DDILIGENT_NO_OPENGL=ON -DDILIGENT_NO_DIRECT3D11=ON -DDILIGENT_NO_DIRECT3D12=ON -DDILIGENT_NO_METAL=ON)
elif [[ "$mode" == "standalone" ]]; then
    mkdir -p "$out/shaders"
    glslc_bin=$(find "$ANDROID_NDK_HOME/shader-tools" -name glslc -type f 2>/dev/null | head -n 1 || true)
    if [[ -n "$glslc_bin" ]]; then
        "$glslc_bin" "$here/shaders/gs_tfx.vert" -o "$out/shaders/gs_tfx.vert.spv"
        "$glslc_bin" "$here/shaders/gs_tfx.frag" -o "$out/shaders/gs_tfx.frag.spv"
        echo "Shaders compiled -> $out/shaders/"
    else
        echo "WARN: glslc tidak ditemukan di NDK; siapkan gs_tfx.{vert,frag}.spv sebelum runtime." >&2
    fi
    cmake_extra+=(-DHL_GSOWN_RR=OFF -DHL_GSOWN_VULKAN=ON)
else
    echo "ERROR: MODE='$mode' tidak dikenal (pakai 'rr' atau 'standalone')." >&2
    exit 1
fi

cmake -S "$here" -B "$out" \
    -DCMAKE_TOOLCHAIN_FILE="$toolchain" \
    -DANDROID_ABI="$abi" \
    -DANDROID_PLATFORM="android-$api" \
    -DCMAKE_BUILD_TYPE=Release \
    -DHL_GSOWN_SHARED=ON \
    "${cmake_extra[@]}"

cmake --build "$out" -j"$(nproc)"
strip_bin=$(find "$ANDROID_NDK_HOME/toolchains/llvm/prebuilt" -name llvm-strip -type f 2>/dev/null | head -n 1 || true)
if [[ -n "$strip_bin" && -f "$out/libhlgs.so" ]]; then
    "$strip_bin" --strip-unneeded "$out/libhlgs.so"
fi
ls -lh "$out/libhlgs.so"
echo "Built ($mode): $out/libhlgs.so"
