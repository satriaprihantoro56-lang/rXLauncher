#!/bin/sh
# Cuts the pacing code out of the renderer as it is and tests it with g++ (no Vulkan needed).
set -e
here=$(cd "$(dirname "$0")" && pwd); gs="$here/../../recomp/android/gsown"; tmp=$(mktemp -d)
sed -n '/^    struct PictureClock/,/^    };/p' "$gs/hlgs_interp.h" > "$tmp/picture_clock.inc"
sed -n '/Picture pacing and the optional pictures/,/^        void flushAndPresent()/p' "$gs/hlgs_vk_backend.cpp" \
  | sed '$d' | sed 's/std::chrono::steady_clock::now()/fakeNow()/g' > "$tmp/pacing.inc"
g++ -std=c++17 -Wall -I "$tmp" -I "$gs" "$here/pace_test.cpp" -o "$tmp/t" -ldl
"$tmp/t"
rm -rf "$tmp"
