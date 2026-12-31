#!/bin/sh
# Regenerates games/nsun5/runtime/hl_interp_vu.cpp. Needs only g++ (no fmt, no rabbitizer).
set -e
here=$(cd "$(dirname "$0")" && pwd); root=$here/../..; r=$root/ps2xRecomp; tmp=$(mktemp -d)
g++ -std=c++20 -I"$here" -I"$r/include" "$here/gen.cpp" "$r/src/lib/mmi_translator.cpp" \
    "$r/src/lib/mmi_translation_helpers.cpp" "$r/src/lib/vu_translator.cpp" "$r/src/lib/vu_translation_helpers.cpp" -o "$tmp/gen"
"$tmp/gen" > "$tmp/out.cpp"
mv "$tmp/out.cpp" "$root/games/nsun5/runtime/hl_interp_vu.cpp"
if [ "$1" = test ]; then
    g++ -std=c++20 -I"$here" -I"$r/include" "$here/difftest_gen.cpp" "$r/src/lib/mmi_translator.cpp" \
        "$r/src/lib/mmi_translation_helpers.cpp" "$r/src/lib/vu_translator.cpp" "$r/src/lib/vu_translation_helpers.cpp" -o "$tmp/dg"
    "$tmp/dg" > "$tmp/recompiled.cpp"
    inc="-I$root/ps2xRuntime/include -I$root/ps2xIOP/include"
    g++ -std=c++20 -msse4.1 -O1 $inc "$here/difftest_main.cpp" "$tmp/recompiled.cpp" \
        "$root/games/nsun5/runtime/hl_interp_vu.cpp" -o "$tmp/diff"
    "$tmp/diff" || { cp "$tmp/diff" /tmp/diffbin; exit 1; }
fi
rm -rf "$tmp"
