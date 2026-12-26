#include "stubs.h"
std::mutex g_hlGifCapMutex;
std::FILE *g_hlVuCap = nullptr;
namespace hl_nvu1 { uint8_t *g_vu1Code = nullptr; uint8_t *g_vu1Data = nullptr; }
namespace hl_perf { bool g_on = false; Cat switchTo(Cat c) { return c; } }
void GS::processGIFPacket(const uint8_t *, uint32_t) {}
void PS2Memory::submitGifPacket(GifPathId, const uint8_t *, uint32_t, bool, bool) {}
