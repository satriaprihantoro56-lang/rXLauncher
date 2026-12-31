#!/usr/bin/env bash
# The game code of the Japanese release (SLPS-25837): a PS2Recomp tree in build/jp/PS2Recomp for
# libnsac2port.so. No game hooks, no NTSC or FPS patches: the Japanese game as it is.
set -euo pipefail
here=$(cd "$(dirname "$0")/../.." && pwd)
B="$here/build/jp"; D="$B/disc"; G="$B/gen"; R="$B/PS2Recomp"
rm -rf "$D" "$G"; mkdir -p "$D" "$G/ovl/modules"
unzip -q -o "$here/tools/disc/jp_code.zip" -d "$D"
tool="python3 $here/tools/nsun5.py"
$tool prepelf "$D/SLPS_258.37" "$G/nsun5_split.elf"
for bin in "$D"/PRG/*.BIN; do
  n=$(basename "$bin" .BIN | tr 'A-Z' 'a-z'); mkdir -p "$G/ovl/$n"
  $tool ovlelf "$bin" "$G/ovl/$n/$n.elf"
done
for bin in "$D"/PRG/*.BIN; do
  n=$(basename "$bin" .BIN | tr 'A-Z' 'a-z')
  others=(); for e in "$G"/ovl/*/*.elf; do [ "$e" = "$G/ovl/$n/$n.elf" ] || others+=("$e"); done
  $tool ovlelf "$bin" "$G/ovl/$n/$n.elf" --from "$G/nsun5_split.elf" "${others[@]}"
done
[ "${1:-}" = "--elf-only" ] && exit 0

mkdir -p "$R"; rm -rf "$R"/*
cp -a "$here"/ps2xAnalyzer "$here"/ps2xIOP "$here"/ps2xRecomp "$here"/ps2xRuntime "$here"/ps2xTest "$here"/CMakeLists.txt "$R/"
cmake -S "$R" -B "$R/build-tools" -G Ninja -DCMAKE_BUILD_TYPE=Release \
  -DPS2X_BUILD_RUNTIME=OFF -DPS2X_BUILD_TEST=OFF -DPS2X_BUILD_STUDIO=OFF
cmake --build "$R/build-tools" -j"$(nproc)"
analyzer="$R/build-tools/ps2xAnalyzer/ps2_analyzer"; recomp="$R/build-tools/ps2xRecomp/ps2_recomp"

cd "$G"
"$analyzer" nsun5_split.elf nsun5_config.toml > analyzer.log 2>&1
sed -i 's|^output = .*|output = "./output/"|' nsun5_config.toml
$tool stubfix nsun5_config.toml --jp
"$recomp" nsun5_config.toml > recomp.log 2>&1
$tool fnmap --jp nsun5_split.elf output nsun5_map.csv --also ovl/*/*.elf
sed -i 's|^ghidra_output = .*|ghidra_output = "nsun5_map.csv"|' nsun5_config.toml
rm -rf output
"$recomp" nsun5_config.toml > recomp.log 2>&1

for bin in "$D"/PRG/*.BIN; do
  n=$(basename "$bin" .BIN | tr 'A-Z' 'a-z'); d="$G/ovl/$n"
  (
    cd "$d"
    "$analyzer" "$n.elf" cfg.toml > analyzer.log 2>&1
    sed -i 's|^output = .*|output = "./output/"|' cfg.toml
    "$recomp" cfg.toml > recomp.log 2>&1
    others=(); for e in "$G"/ovl/*/*.elf; do [ "$e" = "$d/$n.elf" ] || others+=("$e"); done
    $tool fnmap --jp "$n.elf" output map.csv --also "$G/nsun5_split.elf" "${others[@]}"
    sed -i 's|^ghidra_output = .*|ghidra_output = "map.csv"|' cfg.toml
    rm -rf output
    "$recomp" cfg.toml > recomp.log 2>&1
  )
  python3 "$here/games/nsun5/overlays.py" "$n" "$bin" "$d/output" "$G/ovl/modules"
done
python3 "$here/games/nsun5/overlays.py" --list "$G/ovl/modules" adv btl etc
rt="$R/ps2xRuntime"
cp "$here"/games/nsun5/vu1_native/* "$rt/src/lib/vu/"
find "$rt/src/runner" \( -name '*.cpp' -o -name '*.h' -o -name '*.inc' \) ! -name 'main.cpp' -delete
cp "$G"/output/*.cpp "$rt/src/runner/"
cp "$G"/output/*.h "$rt/include/"
cp "$G"/ovl/modules/* "$rt/src/runner/"
cp "$here"/games/nsun5/runtime/*.cpp "$rt/src/runner/"
# fingerprints of the Japanese code, in place of the European ones
python3 "$here/tools/basesig.py" jp "$D" "$rt/src/runner/hl_base_sig.cpp"
# the NTSC data table is for the European program
rm "$rt/src/runner/nsun5_ntsc_data.cpp"
printf '#include <cstdint>\nvoid hlNtscData(uint8_t *) {}\n' > "$rt/src/runner/nsun5_jp_stubs.cpp"
rm -rf "$R/build-tools"
echo "JP code ready: $(ls "$rt"/src/runner/*.cpp | wc -l) files in $rt/src/runner"
