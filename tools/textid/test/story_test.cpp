// g++ -std=c++17 -I recomp/android/host tools/textid/test/story_test.cpp -o /tmp/story_test && /tmp/story_test
#include "hl_story.h"
#include <cassert>
#include <cstdlib>
int main()
{
    uint8_t *ram = static_cast<uint8_t *>(std::calloc(hl_story::kRam, 1));
    const char *en = "2##DUMMY##Yes##No#Ebisu#Do you have a moment now?#Naruto#What is it?";
    const uint32_t base = 0x100000u, n = std::strlen(en);
    std::memcpy(ram + base, en, n);
    ram[base + n + 1] = 0xAB; // data after the block must survive
    auto h = [](const char *t) { return hl_story::hash(reinterpret_cast<const uint8_t *>(t), std::strlen(t)); };
    const HlStoryId table[] = {{h("Do you have a moment now?"), 25, "Ada waktu?"},
                               {h("What is it?"), 11, "Ada apa memangnya?"}};
    hl_story::State s;
    s.repack = true;
    hl_story::apply(ram, s, table, 2);
    const std::string got(reinterpret_cast<char *>(ram + base));
    assert(got.size() == n);
    assert(got.find("#Ebisu#Ada waktu?") != std::string::npos);
    assert(got.find("#Naruto#Ada apa memangnya?") != std::string::npos);
    assert(ram[base + n + 1] == 0xAB);
    s.at = 0x100000u;
    hl_story::apply(ram, s, table, 2); // second pass changes nothing
    assert(got == reinterpret_cast<char *>(ram + base));
    std::puts("ALL PASS");
    std::free(ram);
}
