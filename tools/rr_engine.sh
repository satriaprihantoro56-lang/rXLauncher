#!/usr/bin/env bash
# Monta em build/rr-engine a árvore do motor do Rumble Racing para Android (GPL-3.0), de onde o GS mandiri toma o
# renderizador (GSRasterBackend: CPU e Diligent/Vulkan). Nada disso é copiado para o repositório.
#   engine/BASE do Rumble = commit do PS2Recomp sobre o qual o `engine/` deles é posto por cima.
set -euo pipefail
here=$(cd "$(dirname "$0")/.." && pwd)
RR_URL=https://github.com/Cholifbima/Rumble-Racing-Android
RR_COMMIT=${RR_COMMIT:-55d2d21}          # latest.json: 1.1.1 (testado 2026-12-21)
out=$here/build/rr-engine
[ -f "$out/.ok-$RR_COMMIT" ] && { echo "$out (pronto)"; exit 0; }
rm -rf "$out" "$here/build/rr-src"; mkdir -p "$here/build"
git clone -q --filter=blob:none --no-checkout "$RR_URL" "$here/build/rr-src"
git -C "$here/build/rr-src" checkout -q "$RR_COMMIT"
base=$(awk '{print $1}' "$here/build/rr-src/engine/BASE" | head -1)
git clone -q --filter=blob:none --no-checkout https://github.com/ran-j/PS2Recomp "$out"
git -C "$out" checkout -q "$base"
rm -rf "$out/.git"
cp -r "$here/build/rr-src/engine/." "$out/"; rm -f "$out/BASE"
touch "$out/.ok-$RR_COMMIT"
echo "$out: PS2Recomp $base + Rumble $RR_COMMIT"
