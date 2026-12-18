#!/data/data/com.termux/files/usr/bin/bash
set -eo pipefail
cd "$(dirname "$0")"
exec > >(tee ndk_build.log) 2>&1

NDK_DIR="${1:-${ANDROID_NDK_HOME:-${NDK_HOME:-}}}"
if [ -z "$NDK_DIR" ] || [ ! -f "$NDK_DIR/ndk-build" ]; then
  for cand in "$HOME"/android-ndk-r29* "$HOME"/ndk* "$PREFIX"/opt/android-ndk*; do
    if [ -f "$cand/ndk-build" ]; then
      NDK_DIR="$cand"
      break
    fi
  done
fi

if [ -z "$NDK_DIR" ] || [ ! -f "$NDK_DIR/ndk-build" ]; then
  echo "NDK r29 tidak ditemukan otomatis."
  echo "Jalankan: bash build_so_termux.sh /path/ke/folder/ndk-r29"
  exit 1
fi

echo "Memakai NDK: $NDK_DIR"
rm -rf obj libs
"$NDK_DIR/ndk-build" -j"$(nproc)" \
  NDK_PROJECT_PATH=. \
  APP_BUILD_SCRIPT=cpp/Android.mk \
  NDK_APPLICATION_MK=cpp/Application.mk

echo "=== Selesai! File .so ada di: ==="
ls -lh libs/arm64-v8a/
