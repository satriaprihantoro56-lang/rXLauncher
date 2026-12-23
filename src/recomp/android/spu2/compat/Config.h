// compat: the one setting the mixer reads
#pragma once
#include <cstdint>
#include "R3000A.h"

enum class LimiterModeType : uint8_t
{
    Nominal,
    Turbo,
    Slomo,
    Unlimited,
};

struct HlEmuConfig { struct { bool LightweightMode = false; } SPU2; };
extern HlEmuConfig EmuConfig;
