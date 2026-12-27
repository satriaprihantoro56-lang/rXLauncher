#!/bin/sh
# pakai: run_bank_test.sh /path/SNDDATA.BIN
cd "$(dirname "$0")" && g++ -std=c++17 -O2 -Wall -Wextra bank_test.cpp -o /tmp/bank_test && /tmp/bank_test "$1"
