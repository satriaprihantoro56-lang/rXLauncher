#include "un5k.h"
#include <unordered_map>

Un5K g_un5FpsShift;
uint64_t g_un5Frame = 0;

bool un5FpsOnce(uint32_t site, uint32_t obj)
{
    if (!g_un5FpsShift)
        return true;
    static std::unordered_map<uint64_t, uint64_t> last;
    const uint64_t key = static_cast<uint64_t>(site) << 32 | obj;
    const auto it = last.find(key);
    if (it != last.end() && g_un5Frame - it->second < static_cast<uint64_t>(std::llround(un5K())))
        return false;
    if (last.size() > 512)
        last.clear();
    last[key] = g_un5Frame;
    return true;
}

// Called by the pacer (hl_game): pictures a second in the fight, or 0 = leave the game as it is.
extern "C" __attribute__((used, visibility("default"))) void Nsun5_Un5Fps(int pictures, int newPicture)
{
    g_un5FpsShift.k = pictures > 30 ? static_cast<float>(pictures) / 30.0f : 1.0f;
    if (newPicture)
        ++g_un5Frame;
}
