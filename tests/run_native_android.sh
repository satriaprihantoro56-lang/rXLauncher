#!/bin/sh
# Tests of the SDL-free platform layer on the PC: the surface handshake (TSan too) and the AAudio ring's resampler.
set -e
cd "$(dirname "$0")/.."
CXX="${CXX:-g++}"
$CXX -std=c++20 -Wall -Wextra -pthread -fsanitize=thread -g tests/test_android_native.cpp -o /tmp/hl_t_native && /tmp/hl_t_native
$CXX -std=c++20 -Wall -Wextra -pthread -Inative tests/test_aaudio_resample.cpp -o /tmp/hl_t_aaudio && /tmp/hl_t_aaudio
