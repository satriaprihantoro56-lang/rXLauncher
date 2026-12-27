#!/bin/sh
# Needs g++ and ffmpeg. Makes a test ADX, decodes it with both decoders, compares.
set -e
here=$(cd "$(dirname "$0")" && pwd); tmp=$(mktemp -d)
ffmpeg -v error -f lavfi -i "sine=f=440:r=48000:d=2" -f lavfi -i "anoisesrc=r=48000:d=2:a=0.3:seed=1" \
  -filter_complex "[0][1]amerge=inputs=2" -c:a adpcm_adx "$tmp/t.adx"
ffmpeg -v error -i "$tmp/t.adx" -f s16le -ac 2 "$tmp/ref.raw"
g++ -std=c++17 -O2 -Wall -I "$here/../../recomp/android/host" "$here/adx_test.cpp" -o "$tmp/t"
"$tmp/t" "$tmp/t.adx" "$tmp/ref.raw"
rm -rf "$tmp"
