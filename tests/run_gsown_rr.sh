#!/usr/bin/env bash
# GS mandiri + renderizador do Rumble (CPU) no PC: front-end hlgs -> RrBackend -> GSCpuBackend. ASan/UBSan.
set -euo pipefail
here=$(cd "$(dirname "$0")/.." && pwd)
"$here/tools/rr_engine.sh" >/dev/null
RR=$here/build/rr-engine/ps2xRuntime
G=$here/recomp/android/gsown
out=${TMPDIR:-/tmp}/test_gsown_rr
g++ -std=c++20 -O1 -g -Wall -Wno-unused-parameter -fsanitize=address,undefined -fno-sanitize-recover=undefined \
    -I"$G" -I"$here/recomp/android/host" -I"$RR/include" \
    "$G/hlgs_frontend.cpp" "$G/hlgs_stream.cpp" "$G/hlgs_rr_backend.cpp" \
    "$RR/src/lib/gs/gs_cpu_backend.cpp" "$RR/src/lib/gs/ps2_gs_memory.cpp" \
    "$here/tests/test_gsown_rr.cpp" -o "$out"
"$out"
