#pragma once
#include "common/Pcsx2Types.h"
struct HlPsxCounter { u32 startCycle = 0, deltaCycles = 0; };
extern HlPsxCounter psxCounters[8];
extern u32 psxNextDeltaCounter, psxNextStartCounter;
