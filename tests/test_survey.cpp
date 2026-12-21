// hl_survey.h (HL_NATIVE_SURVEY): the key keeps every field, equal states add up, the report is biggest first.
#include "hl_survey.h"

#include <cstdio>
#include <cstring>
#include <string>

static int g_fail = 0;
static void expect(bool ok, const char *what)
{
    if (!ok) { std::fprintf(stderr, "FAIL: %s\n", what); ++g_fail; }
}

int main()
{
    using namespace hl_survey;
    // FRAME: fbp 0x1C0, fbw 4, fpsm 0 (CT32). TEST: ate 1, zte 1, ztst 2. TEX0: psm 0x13 (T8). PRIM: sprite (6), tme, abe, fge.
    const uint64_t frame = 0x1C0u | (4ull << 16) | (0ull << 24);
    const uint64_t test = 1u | (1ull << 16) | (2ull << 17);
    const uint64_t tex0 = 0x13ull << 20;
    const uint32_t prim = 6u | (1u << 4) | (1u << 5) | (1u << 6);
    char line[256];
    const uint64_t key = makeKey(frame, test, tex0, prim);
    format(line, sizeof(line), 250, key, 1234);
    const std::string s = line;
    expect(s == "[survey] v250 fbp=1c0 fbw=4 fpsm=0 prim=6 tme=1 tpsm=13 zte=1 ztst=2 abe=1 ate=1 fge=1 n=1234", "every field survives the key");

    // without a texture the texture format is not part of the key
    const uint32_t flat = 6u;
    expect(makeKey(frame, test, tex0, flat) == makeKey(frame, test, 0, flat), "no TME: tex0 does not matter");
    expect(makeKey(frame, test, tex0, prim) != makeKey(frame, test, 0x14ull << 20, prim), "TME: texture format matters");
    // the display buffer of the game (fbp 0x70) and a 16-bit target are different states
    expect(makeKey(0x70u | (8ull << 16), test, 0, flat) != makeKey(0x70u | (8ull << 16) | (2ull << 24), test, 0, flat), "fpsm separates states");

    Survey sv;
    sv.add(key, 100);
    sv.add(key, 50);
    sv.add(makeKey(0x70u | (8ull << 16), test, 0, flat), 900);
    sv.add(makeKey(0u | (8ull << 16), test, 0, 3u), 10);
    char *buf = nullptr; size_t len = 0;
    std::FILE *f = open_memstream(&buf, &len);
    sv.report(f, 500, 2);
    std::fclose(f);
    const std::string rep(buf, len);
    std::free(buf);
    expect(rep.find("n=900") < rep.find("n=150"), "biggest state first");
    expect(rep.find("n=10") == std::string::npos, "only the top N lines");
    expect(rep.find("fbp=70 fbw=8") != std::string::npos, "display buffer line");
    sv.clear();
    expect(sv.empty(), "clear");
    if (g_fail == 0) std::puts("test_survey: OK");
    return g_fail == 0 ? 0 : 1;
}
