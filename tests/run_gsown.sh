#!/usr/bin/env bash
# GS mandiri (recomp/android/gsown): compila e roda todos os testes (Etapa A + B1/B2) no PC, com ASan/UBSan.
set -euo pipefail
here=$(cd "$(dirname "$0")/.." && pwd)
G="$here/recomp/android/gsown"
GFX="$here/native/gfx"
tmp="${TMPDIR:-/tmp}"

common_flags=(-std=c++20 -O1 -g -Wall -Wextra -fsanitize=address,undefined -fno-sanitize-recover=undefined
              -I"$G" -I"$here/recomp/android/host" -I"$GFX" -I"$here/native")

echo "=== [1/2] test_gsown (Etapa A + A2 tap) ==="
g++ "${common_flags[@]}" \
    "$G/hlgs_frontend.cpp" "$G/hlgs_stream.cpp" "$G/hlgs_tap.cpp" "$here/tests/test_gsown.cpp" \
    -o "$tmp/test_gsown"
"$tmp/test_gsown"

echo "=== [2/2] test_gsown_b1 (Etapa B1 state/texcache/vertex/soft/vk + B2 ABI) ==="
g++ "${common_flags[@]}" \
    "$G/hlgs_frontend.cpp" "$G/hlgs_stream.cpp" \
    "$G/hlgs_state.cpp" "$G/hlgs_texcache.cpp" "$G/hlgs_vertex.cpp" \
    "$G/hlgs_soft_backend.cpp" "$G/hlgs_vk_backend.cpp" "$G/hlgs_export.cpp" \
    "$GFX/gs_draw_state.cpp" "$GFX/gs_texture.cpp" \
    "$here/tests/test_gsown_b1.cpp" \
    -o "$tmp/test_gsown_b1"
"$tmp/test_gsown_b1"
