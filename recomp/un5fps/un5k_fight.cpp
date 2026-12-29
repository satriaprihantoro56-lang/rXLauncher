// GPL-3 (see NOTICE.md): the fight helpers of UN5-Recomp's un5_fps.cpp by zMath3us that the points in
// un5k_fight.cpppatch call, copied as they are. Their "shift" is 1 while the fight makes 60 pictures (K = 2), else 0.
#include "ps2_runtime.h"
#include "ps2_runtime_macros.h"
#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <numeric>
#include <string>
#include <unordered_map>
#include <utility>
#include <vector>

int g_ps2EeNoPreempt = 0; // > 0: a helper is inside the game's code and must finish (EeScheduler.cpp, apply.py)
extern uint64_t g_un5Frame;
bool un5kFrameStep(); // un5k.cpp

namespace un5h
{
int g_un5FpsShift = 0;
int g_un5FpsActorDt = 1;
int g_un5FpsAnimFull = 0;
uint64_t g_un5FpsVsyncTick = 0;
std::atomic<uint64_t> g_ps2GameFrames{0};
inline int un5FpsFrameStep() { return un5kFrameStep() ? 1 : 0; }
struct GuestNoPreempt
{
    GuestNoPreempt() { ++g_ps2EeNoPreempt; }
    ~GuestNoPreempt() { --g_ps2EeNoPreempt; }
    GuestNoPreempt(const GuestNoPreempt &) = delete;
    GuestNoPreempt &operator=(const GuestNoPreempt &) = delete;
};
struct GuestCallScope
{
    explicit GuestCallScope(R5900Context *ctx) : m_ctx(ctx), m_saved(*ctx) {}
    ~GuestCallScope() { *m_ctx = m_saved; }
    GuestNoPreempt m_hold;
    R5900Context *m_ctx;
    R5900Context m_saved;
};
static bool velLastVsync()
{
    const uint64_t k = 1ull << g_un5FpsShift;
    return g_ps2GameFrames.load(std::memory_order_relaxed) % k == k - 1u;
}
    const uint32_t kPushField[] = {0x364, 0x368, 0x36C, 0x370, 0x374, 0x378, 0x37C,
                                   0x514, 0x518, 0x51C, 0x520, 0x524, 0x528, 0x52C};
    constexpr int kPushFields = 14;
    struct PushLatch
    {
        uint64_t group = ~0ull;
        uint32_t v[kPushFields] = {};
    };
    std::unordered_map<uint32_t, PushLatch> g_pushLatch; // skill -> its fields at the start of the 30 fps frame
    uint32_t g_pushSaved[kPushFields];
    int g_pushHeld = 0;
    uint32_t g_pushOwner = 0;
    std::unordered_map<uint32_t, std::array<float, 3>> g_pushSphere; // sphere -> the place given to it here
    float g_pushFrom[3];
    struct PushMove
    {
        uint32_t skill = 0;
        int calls = 0; // vsyncs since the last whole step (a pause can leave the frame in two pieces)
        float d[3] = {};
    };
    int g_pushTimes = 1;      // the vsyncs of the frame done by this call: more than one when the jutsu began inside it
    uint32_t g_pushDt = 0;    // the owner's +0x1AC while it is that many times larger
    std::unordered_map<uint32_t, PushMove> g_pushMove; // fighter -> moved by its jutsu in this frame, before its last vsync
    const bool g_pushGrid = [] { const char *e = std::getenv("PS2_UN5_FPS_PUSHGRID"); return !(e && *e == '0'); }();
bool un5FpsPushOn() { return g_un5FpsShift && g_pushGrid; }
float un5FpsPushScale() { return un5FpsPushOn() ? static_cast<float>(1 << g_un5FpsShift) / static_cast<float>(g_pushTimes) : 1.0f; }
void un5FpsPushBegin(uint8_t *rdram, uint32_t skill)
{
    g_pushHeld = 0;
    g_pushOwner = 0;
    skill &= 0x01FFFFFFu;
    if (!un5FpsPushOn() || skill >= 0x2000000u - 0x600u)
        return;
    uint32_t owner;
    std::memcpy(&owner, rdram + skill + 0x31Cu, 4);
    owner &= 0x01FFFFFFu;
    if (owner && owner < 0x2000000u - 0x1000u)
    {
        g_pushOwner = owner;
        std::memcpy(g_pushFrom, rdram + owner + 0x30u, 12);
    }
    for (int i = 0; i < kPushFields; ++i)
        std::memcpy(&g_pushSaved[i], rdram + skill + kPushField[i], 4);
    PushLatch &l = g_pushLatch[skill];
    const uint64_t group = g_ps2GameFrames.load(std::memory_order_relaxed) >> g_un5FpsShift;
    if (l.group != group || un5FpsFrameStep())
    {
        l.group = group;
        std::memcpy(l.v, g_pushSaved, sizeof l.v);
    }
    // the jutsu gave itself new speeds inside the frame: they start in the next one
    const bool changed = std::memcmp(l.v, g_pushSaved, sizeof l.v) != 0;
    if (changed)
        for (int i = 0; i < kPushFields; ++i)
            std::memcpy(rdram + skill + kPushField[i], &l.v[i], 4);
    if (velLastVsync())
    {
        g_pushHeld = changed;
        PushMove &m = g_pushMove[g_pushOwner];
        const int k = 1 << g_un5FpsShift;
        g_pushTimes = m.skill == skill ? std::max(1, k - m.calls) : k;
        if (g_pushOwner && g_pushTimes > 1)
        {
            float dt;
            std::memcpy(&g_pushDt, rdram + g_pushOwner + 0x1ACu, 4);
            std::memcpy(&dt, &g_pushDt, 4);
            dt *= static_cast<float>(g_pushTimes);
            std::memcpy(rdram + g_pushOwner + 0x1ACu, &dt, 4);
        }
        return;
    }
    const uint32_t none = 2u, off = 1u;
    std::memcpy(rdram + skill + 0x520u, &none, 4);
    std::memcpy(rdram + skill + 0x52Cu, &off, 4);
    g_pushHeld = 1;
}
void un5FpsPushEnd(uint8_t *rdram, uint32_t skill)
{
    if (g_pushOwner)
    {
        PushMove &m = g_pushMove[g_pushOwner];
        if (velLastVsync())
        {
            if (g_pushTimes > 1)
                std::memcpy(rdram + g_pushOwner + 0x1ACu, &g_pushDt, 4);
            g_pushTimes = 1;
            m = PushMove{skill & 0x01FFFFFFu, 0, {}};
        }
        else
        {
            if (m.skill != (skill & 0x01FFFFFFu))
                m = PushMove{skill & 0x01FFFFFFu, 0, {}};
            float to[3];
            std::memcpy(to, rdram + g_pushOwner + 0x30u, 12);
            for (int i = 0; i < 3; ++i)
                m.d[i] += to[i] - g_pushFrom[i];
            ++m.calls;
        }
    }
    g_pushOwner = 0;
    if (!g_pushHeld)
        return;
    g_pushHeld = 0;
    skill &= 0x01FFFFFFu;
    for (int i = 0; i < kPushFields; ++i)
        std::memcpy(rdram + skill + kPushField[i], &g_pushSaved[i], 4);
}
void un5FpsHitboxPlace(uint8_t *rdram, uint32_t fighter, uint32_t center)
{
    if (!un5FpsPushOn() || !velLastVsync())
        return;
    auto it = g_pushMove.find(fighter & 0x01FFFFFFu);
    if (it == g_pushMove.end() || !it->second.calls)
        return;
    center &= 0x01FFFFFFu;
    std::array<float, 3> p;
    std::memcpy(p.data(), rdram + center, 12);
    auto was = g_pushSphere.find(center);
    if (was != g_pushSphere.end() && was->second == p)
        return; // not placed again since the last time
    for (int i = 0; i < 3; ++i)
        p[i] -= it->second.d[i];
    std::memcpy(rdram + center, p.data(), 12);
    g_pushSphere[center] = p;
}
void un5FpsSkillSpheres(uint8_t *rdram, uint32_t skill)
{
    skill &= 0x01FFFFFFu;
    if (!un5FpsPushOn() || !velLastVsync() || skill >= 0x2000000u - 0x1100u)
        return;
    const auto word = [&](uint32_t a) {
        uint32_t v = 0;
        if (a < 0x2000000u - 4u)
            std::memcpy(&v, rdram + a, 4);
        return v & 0x01FFFFFFu;
    };
    const uint32_t owner = word(skill + 0x31Cu);
    if (!owner || owner >= 0x2000000u - 0x1000u || !g_pushMove.count(owner))
        return;
    float o[3];
    std::memcpy(o, rdram + owner + 0x30u, 12);
    for (uint32_t c = skill + 0xF30u; c < skill + 0xF30u + 5u * 0x24u; c += 0x24u)
    {
        if (word(c) != 1u)
            continue;
        uint32_t n = word(c + 0x18u);
        for (int i = 0; n && i < 8; ++i, n = word(n + 0x20u))
        {
            const uint32_t sph = word(n + 0x24u);
            if (!sph || (sph & 15u) || sph >= 0x2000000u - 0x30u)
                continue;
            float p[3];
            std::memcpy(p, rdram + sph + 0x20u, 12);
            if (std::fabs(p[0] - o[0]) < 200.0f && std::fabs(p[1] - o[1]) < 200.0f)
                un5FpsHitboxPlace(rdram, owner, sph + 0x20u);
        }
    }
}
int g_un5FpsSkill = 2;
void un5FpsSkillClock(uint8_t *rdram, uint32_t skill, int hide);
int un5FpsSkillClockHold()
{
    return g_un5FpsSkill == 3 && g_un5FpsShift && !un5FpsFrameStep();
}
void un5FpsSkillClock(uint8_t *rdram, uint32_t skill, int hide)
{
    static uint32_t s_skill = 0;
    static int32_t s_saved = 0;
    if (s_skill && rdram) // restaura (tambem se a anterior ficou aberta por preempcao)
    {
        std::memcpy(rdram + s_skill + 0x1DCu, &s_saved, 4);
        s_skill = 0;
    }
    if (!hide || skill >= 0x2000000u - 0x600u || !un5FpsSkillClockHold())
        return;
    std::memcpy(&s_saved, rdram + skill + 0x1DCu, 4);
    const int32_t off = -0x40000000;
    std::memcpy(rdram + skill + 0x1DCu, &off, 4);
    s_skill = skill;
}
int g_un5FpsSkillRec = 0;
    struct SkillAnim
    {
        uint32_t motion, delta, a2, anim, ra;
        bool again; // o mesmo avanco (motion, ra, anim) tambem veio no tick anterior: so esses sao adiantados
    };
    struct SkillAnims
    {
        std::vector<SkillAnim> list; // avancos do ultimo tick
        std::vector<SkillAnim> prev; // do tick anterior
        size_t next = 0;             // repeticao em andamento: proximo avanco (uma troca de thread volta no meio)
        bool replaying = false;
    };
    std::unordered_map<uint32_t, SkillAnims> g_skillAnims; // por skill
    struct SkillPre
    {
        uint32_t anim;
        int32_t pre; // quanto os quadros parciais adiantaram (8.8) desde o ultimo tick
    };
    std::unordered_map<uint32_t, SkillPre> g_skillPre; // por motion
    uint32_t g_skillCur = 0;
    FILE *skillLog()
    {
        static FILE *s_log = [] {
            const char *e = std::getenv("PS2_UN5_SKILLLOG");
            return (e && e[0] == '1') ? std::fopen("un5_skill.log", "w") : nullptr;
        }();
        return s_log;
    }
uint64_t g_skillLastVsync = 0;
uint32_t g_skillForce = 0;
void un5FpsSkillForceNow(uint32_t skill)
{
    g_skillForce = skill;
}
void un5FpsSkillTrigger(uint32_t skill, int which, uint32_t held, uint32_t asked)
{
    static std::unordered_map<uint32_t, std::pair<uint64_t, uint32_t>> s_last;
    if (s_last.size() > 64)
        s_last.clear();
    auto &l = s_last[skill * 2u + static_cast<uint32_t>(which)];
    const bool same = l.second == asked && l.first && g_un5FpsVsyncTick - l.first <= 1u;
    l = {g_un5FpsVsyncTick, asked};
    if (held != asked && !same)
        un5FpsSkillForceNow(skill);
}
void un5FpsObjEnd();
    struct ObjOwner
    {
        uint32_t skill;
        uint64_t last[4] = {~0ull, ~0ull, ~0ull, ~0ull}; // ultimo quadro do jogo em que cada site rodou
        int32_t pend = 0;   // hit delay pendente (-N, flag 4) visto no alvo (+0x9D4) fora do passo do objeto
        int32_t hold = 0;   // -N gravado pelo proprio passo (0x22bea0 em 0x798958): esse o jogo troca antes do passo seguinte
        int32_t holdN = 0;  // N do ultimo segurar e passos desde ele
        int32_t runs = 0;
    };
    std::unordered_map<uint32_t, ObjOwner> g_objBorn; // objeto -> dono e sites
    int g_objOpen = 0;
void un5FpsObjTrack(uint32_t obj, uint32_t skill)
{
    if (g_objBorn.size() > 256)
        g_objBorn.clear();
    g_objBorn[obj & 0x01FFFFFFu] = ObjOwner{skill & 0x01FFFFFFu};
}
int un5FpsObjTracked(uint32_t obj)
{
    return g_objBorn.count(obj & 0x01FFFFFFu) ? 1 : 0;
}
int un5FpsObjOwned(uint32_t obj)
{
    auto it = g_objBorn.find(obj & 0x01FFFFFFu);
    return it != g_objBorn.end() && it->second.skill ? 1 : 0;
}
void un5FpsActLog(const uint8_t *rdram, uint32_t obj, uint32_t fn)
{
    static const bool s_on = std::getenv("PS2_UN5_ACTLOG") != nullptr;
    if (!s_on)
        return;
    obj &= 0x01FFFFFFu;
    uint32_t vt, st;
    int16_t wait, age, n294, n298;
    float dt, pos[4];
    std::memcpy(&vt, rdram + obj + 0x50u, 4);
    std::memcpy(&st, rdram + obj + 0x80u, 4);
    std::memcpy(&wait, rdram + obj + 0x84u, 2);
    std::memcpy(&age, rdram + obj + 0x200u, 2);
    std::memcpy(&n294, rdram + obj + 0x294u, 2);
    std::memcpy(&n298, rdram + obj + 0x298u, 2);
    std::memcpy(&dt, rdram + obj + 0x278u, 4);
    std::memcpy(pos, rdram + obj + 0x30u, 16);
    std::fprintf(stderr, "[act] f %llu %06x vt %06x fn %06x +80 %x wait %d age %d %d %d dt %.3f pos %.1f %.1f %.1f\n",
                 (unsigned long long)g_ps2GameFrames.load(std::memory_order_relaxed), obj, vt, fn, st, wait, age, n294, n298, dt, pos[0], pos[1], pos[2]);
}
float un5FpsGridAcc(const uint8_t *rdram, uint32_t accAddr, float dt, bool first)
{
    static const bool s_on = [] { const char *e = std::getenv("PS2_UN5_FPS_SKGRID"); return !(e && e[0] == '0'); }();
    if (!s_on || !g_un5FpsShift || g_un5FpsSkill != 2 || dt != 1.0f / static_cast<float>(1 << g_un5FpsShift))
        return dt;
    float acc;
    std::memcpy(&acc, rdram + (accAddr & 0x01FFFFFFu), 4);
    if (!(acc >= 0.0f && acc < 1.0f))
        return dt;
    // in a 30 fps frame the fighters' hits are resolved, then they move and are animated, then the jutsus step: the last
    // vsync of the frame (on the first the owner's animation is between two frames, and it ended before the 4th blow of
    // GAV001). `first`: the objects that look at their contacts themselves, which last one vsync (Shikamaru's paper bombs): with the hits.
    const uint64_t k = 1ull << g_un5FpsShift;
    if (g_ps2GameFrames.load(std::memory_order_relaxed) % k == (first ? 0u : k - 1u))
        return 1.0f - acc;
    return acc + dt < 1.0f ? dt : 0.0f;
}
static const bool g_objGrid = [] { const char *e = std::getenv("PS2_UN5_FPS_OBJGRID"); return !(e && e[0] == '0'); }();
int un5FpsObjRun(uint32_t obj, int site)
{
    if (!g_un5FpsShift || site < 0 || site > 3)
        return 1;
    auto it = g_objBorn.find(obj & 0x01FFFFFFu);
    if (it == g_objBorn.end())
        return 1;
    const uint64_t f = g_ps2GameFrames.load(std::memory_order_relaxed);
    uint64_t &last = it->second.last[site];
    int r = 1;
    if (last == f)
        r = 1; // mais de uma chamada no mesmo quadro
    else if (site == 2 && g_objGrid)
    {
        // on the grid of the hit pipeline (hit stop, reactions), not on one of its own from the object's first
        // frame: half of the objects stepped between two grid frames, saw the victim's pending stop already started, and
        // the second blow was lost (JRB001's rock, GAV001)
        r = un5FpsFrameStep();
        if (r)
            last = f;
    }
    else if (last != ~0ull && f - last < (1ull << g_un5FpsShift) && f >= last)
        r = 0;
    else
        last = f;
    return r;
}
int un5FpsObjRanNow(uint32_t obj, int site)
{
    if (!g_un5FpsShift || site < 0 || site > 3)
        return 1;
    auto it = g_objBorn.find(obj & 0x01FFFFFFu);
    if (it == g_objBorn.end())
        return 1;
    return it->second.last[site] == g_ps2GameFrames.load(std::memory_order_relaxed) ? 1 : 0;
}
int un5FpsObjBegin(uint32_t obj)
{
    un5FpsObjEnd();
    if (!un5FpsObjRun(obj, 0))
        return 0;
    if (g_un5FpsShift && un5FpsObjTracked(obj))
    {
        g_objOpen = 1;
        ++g_un5FpsAnimFull;
    }
    return 1;
}
int un5FpsObjStep(uint8_t *rdram, uint32_t obj, int first)
{
    obj &= 0x01FFFFFFu;
    if (!g_un5FpsShift || !obj || obj >= 0x2000000u - 0xB00u)
        return 1;
    uint32_t owner;
    std::memcpy(&owner, rdram + obj + 0x944u, 4);
    owner &= 0x01FFFFFFu;
    if (!owner || owner >= 0x2000000u - 0x200u)
        return 1;
    float acc, dt;
    std::memcpy(&acc, rdram + obj + 0xADCu, 4);
    std::memcpy(&dt, rdram + owner + 0x1ACu, 4);
    if (!(acc >= 0.0f && acc < 4.0f))
        acc = 0.0f;
    acc += un5FpsGridAcc(rdram, obj + 0xADCu, dt, first != 0);
    const int run = acc >= 0.999f;
    if (run)
        acc -= 1.0f;
    if (acc < 0.0f)
        acc = 0.0f;
    std::memcpy(rdram + obj + 0xADCu, &acc, 4);
    if (!run)
        rdram[obj + 0xAE4u] |= 1u;
    return run;
}
void un5FpsObjEnd()
{
    if (g_objOpen)
    {
        g_objOpen = 0;
        --g_un5FpsAnimFull;
    }
}
void un5FpsSkillObjHitPre(uint8_t *rdram, uint32_t victim)
{
    victim &= 0x01FFFFFFu;
    if (!g_un5FpsShift || !g_un5FpsSkill || victim >= 0x2000000u - 0x400u)
        return;
    int32_t t;
    uint16_t fl;
    std::memcpy(&t, rdram + victim + 0x230u, 4);
    std::memcpy(&fl, rdram + victim + 0x226u, 2);
    if (t <= 0 || (fl & 4u))
        return;
    const int32_t m1 = -t; // o -N do segurar (1) ou do hit delay da reacao (4) antes da troca
    const float f = static_cast<float>(m1), z = 0.0f;
    fl = static_cast<uint16_t>(((fl | 3u) & 0xFFF3u) | 4u);
    std::memcpy(rdram + victim + 0x226u, &fl, 2);
    std::memcpy(rdram + victim + 0x230u, &m1, 4);
    std::memcpy(rdram + victim + 0x22Cu, &m1, 4);
    std::memcpy(rdram + victim + 0x228u, &m1, 4);
    std::memcpy(rdram + victim + 0x23Cu, &f, 4);
    std::memcpy(rdram + victim + 0x238u, &f, 4);
    std::memcpy(rdram + victim + 0x234u, &f, 4);
    std::memcpy(rdram + victim + 0x240u, &z, 4);
}
void un5FpsObjTargetSync(uint8_t *rdram, uint32_t obj, int run)
{
    obj &= 0x01FFFFFFu;
    if (!g_un5FpsShift || obj >= 0x2000000u - 0xA00u)
        return;
    auto it = g_objBorn.find(obj);
    if (it == g_objBorn.end() || it->second.skill)
        return;
    uint32_t c;
    std::memcpy(&c, rdram + obj + 0x9D4u, 4);
    c &= 0x01FFFFFFu;
    if (!c || c >= 0x2000000u - 0x400u)
        return;
    int32_t t;
    uint16_t fl;
    std::memcpy(&t, rdram + c + 0x230u, 4);
    std::memcpy(&fl, rdram + c + 0x226u, 2);
    ObjOwner &o = it->second;
    if (!run)
    {
        if ((fl & 4u) && t < 0 && t != o.hold)
            o.pend = t;
        if (o.hold && !((fl & 4u) && t == o.hold))
            o.hold = 0; // o segurar ja foi trocado (ou sobrescrito): o proximo pendente e da reacao
        return;
    }
    // the count of the hold waits for the end of the victim's hit stop (+0x200 block): let go before it, the second blow of
    // Kabuto's dead soldier came inside the pause of the first and was lost
    int32_t stop;
    std::memcpy(&stop, rdram + c + 0x20Cu, 4);
    if (stop == 0)
        ++o.runs;
    if (o.pend < 0 && !(fl & 4u) && t > 0 && t <= -o.pend && t >= -o.pend - (1 << g_un5FpsShift))
    {
        t = -o.pend;
        std::memcpy(rdram + c + 0x230u, &t, 4);
        un5FpsSkillObjHitPre(rdram, c); // grava -N pendente (flag 4)
    }
    else if (stop == 0 && o.pend == 0 && o.holdN > 0 && o.runs >= o.holdN + 2 && !(fl & 4u) && t > 0 && t <= o.holdN)
    {
        // so o segurar do passo: em 30 fps ele (-N, trocado para +N e contado 1.0 por quadro) chega a 0 no passo N + 2
        // (areia do Gaara: hit a cada 3 quadros); em 60/120 a troca e a contagem 1/k acabavam um quadro depois (4)
        const int32_t z = 0;
        const float zf = 0.0f;
        std::memcpy(rdram + c + 0x230u, &z, 4);
        std::memcpy(rdram + c + 0x22Cu, &z, 4);
        std::memcpy(rdram + c + 0x228u, &z, 4);
        std::memcpy(rdram + c + 0x234u, &zf, 4);
        std::memcpy(rdram + c + 0x238u, &zf, 4);
        std::memcpy(rdram + c + 0x23Cu, &zf, 4);
        std::memcpy(rdram + c + 0x240u, &zf, 4);
        o.holdN = 0;
    }
    o.pend = 0;
}
void un5FpsObjHold(uint32_t obj, int32_t n) // 0x798958: 0x22bea0(alvo, n, 1) do passo
{
    auto it = g_objBorn.find(obj & 0x01FFFFFFu);
    if (it != g_objBorn.end())
    {
        it->second.hold = n > 0 ? -n : 0;
        it->second.holdN = n > 0 ? n : 0;
        it->second.runs = 0;
    }
}
void un5FpsObjAnimOpen(uint8_t *rdram, uint32_t obj, int base)
{
    un5FpsObjEnd();
    obj &= 0x01FFFFFFu;
    if (!g_un5FpsShift || obj >= 0x2000000u - 0xB00u)
        return;
    // base com +0x948 != 0: sem o acumulador, roda a todo vsync (meio passo e o certo)
    if (base && (rdram[obj + 0x948u] | rdram[obj + 0x949u] | rdram[obj + 0x94Au] | rdram[obj + 0x94Bu]))
        return;
    g_objOpen = 1;
    ++g_un5FpsAnimFull;
}
float un5FpsCharDt(uint8_t *rdram, uint32_t ch)
{
    ch &= 0x01FFFFFFu;
    if (!ch || ch >= 0x2000000u - 0x200u)
        return 1.0f;
    float f;
    std::memcpy(&f, rdram + ch + 0x1ACu, 4);
    return f;
}
std::vector<uint32_t> g_skillNew; // criados e ainda sem update (primeiro update completo)
void un5FpsSkillNew(uint32_t skill)
{
    if (g_skillNew.size() >= 16) // criados sem nunca rodar o update
        g_skillNew.erase(g_skillNew.begin());
    g_skillNew.push_back(skill);
    g_skillAnims.erase(skill); // endereco reaproveitado de um skill antigo
}
int un5FpsSkillForceFull(uint32_t skill)
{
    if (auto it = std::find(g_skillNew.begin(), g_skillNew.end(), skill); it != g_skillNew.end())
    {
        g_skillNew.erase(it);
        return 1;
    }
    if (!skill || g_skillForce != skill)
        return 0;
    g_skillForce = 0;
    return 1;
}
int un5FpsSkillTick(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime, uint32_t skill, int full)
{
    static int s_open = 0;
    if (full < 0)
    {
        un5FpsSkillClock(rdram, 0, 0);
        if (s_open == 1)
            --g_un5FpsAnimFull;
        s_open = 0;
        g_skillCur = 0;
        g_un5FpsSkillRec = 0;
        return 0;
    }
    const bool on = g_un5FpsSkill && g_un5FpsShift;
    g_skillLastVsync = g_un5FpsVsyncTick;
    auto it = g_skillAnims.find(skill);
    const bool resuming = !full && it != g_skillAnims.end() && it->second.replaying;
    if (FILE *f = skillLog(); f && !resuming && rdram && skill && skill < 0x2000000u - 0x600u)
    {
        int32_t id, fr, ph;
        float acc;
        std::memcpy(&id, rdram + skill + 0x56Cu, 4);
        std::memcpy(&acc, rdram + skill + 0x1E4u, 4);
        std::memcpy(&fr, rdram + skill + 4u, 4);
        std::memcpy(&ph, rdram + skill + 8u, 4);
        float p[6] = {}; // posicao (+0x30) do dono (+0x31C) e do outro (+0x4CC)
        for (int c = 0; c < 2; ++c)
        {
            uint32_t ch;
            std::memcpy(&ch, rdram + skill + (c ? 0x4CCu : 0x31Cu), 4);
            ch &= 0x01FFFFFFu;
            if (ch && ch < 0x2000000u - 0x40u)
                std::memcpy(&p[c * 3], rdram + ch + 0x30u, 12);
        }
        std::fprintf(f, "v%llu f%llu skill=%06x id=%d acc=%.3f %s fase=%d q=%d shift=%d modo=%d | dono %.1f %.1f %.1f | outro %.1f %.1f %.1f\n",
                     static_cast<unsigned long long>(g_un5FpsVsyncTick),
                     static_cast<unsigned long long>(g_ps2GameFrames.load(std::memory_order_relaxed)), skill, id, acc,
                     full ? "TICK" : "parcial", ph, fr, g_un5FpsShift, g_un5FpsSkill, p[0], p[1], p[2], p[3], p[4], p[5]);
        if (uint32_t vc; std::memcpy(&vc, rdram + skill + 0x4CCu, 4), vc &= 0x01FFFFFFu, vc && vc < 0x2000000u - 0x1000u) // [diag] vitima
        {
            int16_t s18e, s190;
            int32_t t20c, t230, e5c;
            float vx, vy, f1ac;
            std::memcpy(&s18e, rdram + vc + 0x18Eu, 2);
            std::memcpy(&s190, rdram + vc + 0x190u, 2);
            std::memcpy(&t20c, rdram + vc + 0x20Cu, 4);
            std::memcpy(&t230, rdram + vc + 0x230u, 4);
            std::memcpy(&e5c, rdram + vc + 0xE5Cu, 4);
            std::memcpy(&vx, rdram + vc + 0x994u, 4);
            std::memcpy(&vy, rdram + vc + 0x998u, 4);
            std::memcpy(&f1ac, rdram + vc + 0x1ACu, 4);
            std::fprintf(f, "    vitima %06x st %d/%x t200 %d t224 %d e5c %d v %.2f %.2f 1AC %.3f\n", vc, s18e, static_cast<uint16_t>(s190), t20c,
                         t230, e5c, vx, vy, f1ac);
        }
        { // motion do skill (+0x320), gatilho +0x358, pedido +0x16C, flag +0xF06
            uint32_t m, tr, fr = 0, nf = 0;
            uint16_t sp = 0;
            std::memcpy(&m, rdram + skill + 0x320u, 4);
            std::memcpy(&tr, rdram + skill + 0x358u, 4);
            m &= 0x01FFFFFFu;
            if (m && m < 0x2000000u - 0x100u)
            {
                std::memcpy(&fr, rdram + m + 0xF0u, 4);
                std::memcpy(&sp, rdram + m + 0x94u, 2);
                uint32_t an;
                std::memcpy(&an, rdram + m + 0x90u, 4);
                an &= 0x01FFFFFFu;
                if (an && an < 0x2000000u - 0x10u)
                    std::memcpy(&nf, rdram + an + 0xCu, 4);
            }
            std::fprintf(f, "    skmo %06x quadro %.2f/%u vel %u gat %08x ped %02x f06 %u\n", m, fr / 256.0f, nf, sp, tr,
                         rdram[skill + 0x16Cu], rdram[skill + 0xF06u]);
        }
        for (const auto &ob : g_objBorn) // objetos do jutsu na grade de 30 fps: vida +0x60, estado +0x64, +0x90C, timer +0x930
        {
            const uint32_t o = ob.first;
            if (ob.second.skill != (skill & 0x01FFFFFFu) || o >= 0x2000000u - 0xC60u)
                continue;
            int32_t life, st, t930;
            float q[3];
            std::memcpy(&life, rdram + o + 0x60u, 4);
            std::memcpy(&st, rdram + o + 0x64u, 4);
            std::memcpy(&t930, rdram + o + 0x930u, 4);
            std::memcpy(q, rdram + o + 0x30u, 12);
            std::fprintf(f, "    obj %06x vida %d est %d 90c %02x c50 %u t930 %d pos %.1f %.1f %.1f\n", o, life, st,
                         rdram[o + 0x90Cu], rdram[o + 0xC50u], t930, q[0], q[1], q[2]);
        }
        std::fflush(f);
    }
    if (full)
    {
        if (on && !s_open)
        {
            if (g_un5FpsSkill == 1)
            {
                s_open = 1;
                ++g_un5FpsAnimFull;
            }
            else
            {
                s_open = 2;
                g_skillCur = skill;
                SkillAnims &sa = g_skillAnims[skill];
                sa.prev.swap(sa.list);
                sa.list.clear();
                sa.next = 0;
                sa.replaying = false;
                g_un5FpsSkillRec = 1;
            }
        }
        return 0;
    }
    // quadro parcial: repete os avancos do ultimo tick deste skill (cada um anda 1/k pelo avanco central). A chamada vai
    // pelo despacho do runtime com retorno em 0x7aded8 (este ponto): numa troca de thread no meio, a funcao sai (1) e,
    // na volta, este ponto roda de novo e segue do avanco seguinte. O codigo depois daqui so usa $s2 (preservado).
    if (!on || g_un5FpsSkill != 2 || !ctx || !runtime || g_un5FpsAnimFull || it == g_skillAnims.end())
        return 0;
    SkillAnims &sa = it->second;
    if (!sa.replaying)
    {
        sa.next = 0;
        sa.replaying = true;
    }
    while (sa.next < sa.list.size())
    {
        const SkillAnim e = sa.list[sa.next++];
        if (!e.again)
            continue;
        uint32_t anim;
        std::memcpy(&anim, rdram + e.motion + 0x90u, 4);
        if (anim != e.anim || !anim) // motion trocado ou liberado depois do tick
            continue;
        SkillPre &pr = g_skillPre[e.motion];
        if (pr.anim != anim)
            pr = {anim, 0};
        const int32_t half = static_cast<int32_t>(e.delta >> g_un5FpsShift);
        uint32_t cur; // quadro atual (8.8): o adiantado nao pode cruzar um quadro inteiro (eventos e fim ficam no tick)
        std::memcpy(&cur, rdram + e.motion + 0xF0u, 4);
        if (pr.pre + half >= static_cast<int32_t>(e.delta) || half <= 0 ||
            ((cur + static_cast<uint32_t>(half)) >> 8) != (cur >> 8))
            continue;
        pr.pre += half;
        ctx->r[4] = _mm_set_epi64x(0, static_cast<int64_t>(e.motion));
        ctx->r[5] = _mm_set_epi64x(0, static_cast<int64_t>(e.delta));
        ctx->r[6] = _mm_set_epi64x(0, static_cast<int64_t>(e.a2));
        ctx->r[31] = _mm_set_epi64x(0, static_cast<int64_t>(0x7ADED8u));
        ctx->pc = 0x001BF9A0u;
        // A jutsu hides a piece of its model by zeroing the axes of its root bone after each step (matrix at
        // +0x40, +0x8D = to be recomputed): Crimson Splash folds the body's own four tails away and draws another four. The
        // advance writes the bone again, so the piece was back on every vsync between two steps, flickering: it is folded again.
        const uint32_t parts = READ32(e.motion + 0x100u), count = parts ? READ32(anim + 0x1Cu) : 0u;
        std::vector<uint32_t> folded;
        for (uint32_t i = 0; i < count && i < 1024u; ++i)
        {
            const uint32_t bone = READ32(parts + i * 0x10u) & 0x01FFFFFFu;
            if ((READ32(parts + i * 0x10u + 8u) & 0xFFFFu) != 0x100u || bone < 0x100000u || bone > 0x1FFFF00u)
                continue;
            static const uint8_t kZero[0x30] = {};
            if (std::memcmp(rdram + bone + 0x40u, kZero, sizeof kZero) == 0)
                folded.push_back(bone);
        }
        if (!runtime->dispatchGuestBranch(rdram, ctx, 0x001BF9A0u, 0x7ADED4u, 0x7ADED8u,
                                          PS2Runtime::GuestBranchKind::IndirectCall, "JAL"))
            return 1;
        for (const uint32_t bone : folded)
        {
            std::memset(rdram + bone + 0x40u, 0, 0x30u);
            rdram[bone + 0x8Du] = 1;
        }
    }
    sa.replaying = false;
    ctx->pc = 0x7ADED8u;
    return 0;
}
void un5FpsCutInAnim(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
{
    GuestCallScope keep(ctx);
    const uint32_t self = GPR_U32(ctx, 4);
    for (uint32_t band = 0; band < 2; ++band)
    {
        const uint32_t b = self + 0x450u + band * 0x1C0u;
        const uint32_t obj = READ32(b);
        if (!obj || static_cast<int32_t>(READ32(b + 0x170u)) < 0 || READ8(b + 0x110u) == 0)
            continue;
        ctx->r[4] = _mm_set_epi64x(0, static_cast<int64_t>(obj));
        ctx->r[31] = _mm_set_epi64x(0, static_cast<int64_t>(0x88C420u));
        ctx->pc = 0x00888940u;
        runtime->dispatchGuestBranch(rdram, ctx, 0x00888940u, 0x88C418u, 0x88C420u, PS2Runtime::GuestBranchKind::IndirectCall, "JAL");
        WRITE8(b + 0x110u, READ8(obj + 0xF0u));
    }
}
    struct Thrown
    {
        uint32_t obj;
        uint64_t at;                  // frame of its last step
        float from[9], to[9];         // +0x30..38, angles +0xE0..E8, +0x1E8, +0x1EC, spare
        float shown[9];               // what is in the object now, between two steps
        bool held = false;
    };
    std::unordered_map<uint32_t, Thrown> g_thrown;
    int g_actorAnimHold = 0;
    constexpr uint32_t kThrownFld[8] = {0x30u, 0x34u, 0x38u, 0xE0u, 0xE4u, 0xE8u, 0x1E8u, 0x1ECu};
    void thrownRead(const uint8_t *rdram, uint32_t o, float *v)
    {
        for (int i = 0; i < 8; ++i)
            std::memcpy(&v[i], rdram + o + kThrownFld[i], 4);
    }
    void thrownWrite(uint8_t *rdram, uint32_t o, const float *v)
    {
        for (int i = 0; i < 8; ++i)
            std::memcpy(rdram + o + kThrownFld[i], &v[i], 4);
    }
    void scaleF(uint8_t *rdram, uint32_t a, float k)
    {
        float f;
        std::memcpy(&f, rdram + a, 4);
        f *= k;
        std::memcpy(rdram + a, &f, 4);
    }
    void guestCall(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime, uint32_t fn, uint32_t a0)
    {
        ctx->r[4] = _mm_set_epi64x(0, static_cast<int64_t>(static_cast<int32_t>(a0)));
        ctx->r[31] = _mm_set_epi64x(0, static_cast<int64_t>(0x74B4CCu));
        ctx->pc = fn;
        runtime->dispatchGuestBranch(rdram, ctx, fn, 0x74B4C4u, 0x74B4CCu, PS2Runtime::GuestBranchKind::IndirectCall, "JALR");
    }
int un5FpsActorAnimHeld() { return g_actorAnimHold; }
void un5FpsActLog(const uint8_t *rdram, uint32_t obj, uint32_t fn);
static int actorUpdate(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime) // 0 = over
{
    static const bool s_on = [] { const char *e = std::getenv("PS2_UN5_FPS_THROWN"); return !(e && e[0] == '0'); }();
    const uint32_t self = GPR_U32(ctx, 18), fn = GPR_U32(ctx, 25), o = self & 0x01FFFFFFu;
    const uint32_t vt = READ32(self + 0x50u);
    if (!s_on || !g_un5FpsShift || !g_un5FpsActorDt || READ32(vt + 0x10u) != 0x71EBB0u || fn < 0x740000u || fn >= 0x790000u)
    {
        un5FpsActLog(rdram, self, fn);
        guestCall(rdram, ctx, runtime, fn, self);
        return GPR_U32(ctx, 2) != 0u;
    }
    const uint64_t f = g_ps2GameFrames.load(std::memory_order_relaxed), k = 1ull << g_un5FpsShift;
    const float kf = static_cast<float>(k);
    // The place in between stays in the object until its next update: what follows it (the glow around a thrown shuriken)
    // reads it later in the frame, and with the end of the step back there at once it flew ahead of the shuriken. The step
    // itself starts from the real place (fields somebody else changed meanwhile are left as they are).
    if (auto h = g_thrown.find(o); h != g_thrown.end() && h->second.held)
    {
        for (int i = 0; i < 8; ++i)
        {
            float now;
            std::memcpy(&now, rdram + o + kThrownFld[i], 4);
            if (std::memcmp(&now, &h->second.shown[i], 4) == 0)
                std::memcpy(rdram + o + kThrownFld[i], &h->second.to[i], 4);
        }
        h->second.held = false;
    }
    if (un5FpsFrameStep())
    {
        un5FpsActLog(rdram, self, fn);
        Thrown t{};
        t.obj = o;
        t.at = f;
        thrownRead(rdram, o, t.from);
        const uint32_t side = READ32(GPR_U32(ctx, 28) + 0x50u) & 0x01FFFFFFu;
        scaleF(rdram, o + 0x278u, kf);
        scaleF(rdram, side + 0xC8u, kf);
        scaleF(rdram, side + 0xCCu, kf);
        g_un5FpsActorDt = 0;
        guestCall(rdram, ctx, runtime, fn, self);
        g_un5FpsActorDt = 1;
        scaleF(rdram, side + 0xC8u, 1.0f / kf);
        scaleF(rdram, side + 0xCCu, 1.0f / kf);
        scaleF(rdram, o + 0x278u, 1.0f / kf);
        if (GPR_U32(ctx, 2) == 0u)
        {
            g_thrown.erase(o);        // the caller deletes it
            return 0;
        }
        thrownRead(rdram, o, t.to);
        g_thrown[o] = t;
    }
    const int16_t state = static_cast<int16_t>(READ16(self + 0x7Eu));
    auto it = g_thrown.find(o);
    if (it != g_thrown.end() && f - it->second.at < k && static_cast<int16_t>(READ16(self + 0x84u)) <= 0 && READ8(self + 0x89u) && state != 6 && state != 7)
    {
        GuestCallScope keep(ctx);
        Thrown &t = it->second;
        const float u = static_cast<float>(f - t.at + 1u) / kf;
        float v[9];
        for (int i = 0; i < 8; ++i)
        {
            float d = t.to[i] - t.from[i];
            if (i >= 3 && i <= 5)     // angles: the short way
                d = std::remainder(d, 6.2831853f);
            v[i] = std::fabs(d) < 400.0f ? t.to[i] - d * (1.0f - u) : t.to[i];
        }
        thrownRead(rdram, o, t.to);
        thrownWrite(rdram, o, v);
        std::memcpy(t.shown, v, sizeof v);
        t.held = true;
        guestCall(rdram, ctx, runtime, READ32(vt + 0x4Cu), self);
        g_actorAnimHold = f == t.at;  // the update itself moved the model's animation on
        guestCall(rdram, ctx, runtime, 0x742E90u, self);
        g_actorAnimHold = 0;
        if (state == 2)
            guestCall(rdram, ctx, runtime, READ32(vt + 0x2Cu), self);
    }
    return 1;
}
static int g_actorGone = 0;
int un5FpsActorGone() { return g_actorGone; }
void un5FpsActorUpdate(uint8_t *rdram, R5900Context *ctx, PS2Runtime *runtime)
{
    GuestNoPreempt hold;
    g_actorGone = !actorUpdate(rdram, ctx, runtime);
    SET_GPR_S32(ctx, 25, 0x71EBB0);
}
int un5FpsObjTracked(uint32_t obj); // acima: objeto de jutsu na grade de 30 fps
    bool g_uj = false;
    bool g_uj60 = false;
    uint32_t g_battleStatus = ~0u;
    uint8_t *g_rdram = nullptr;
    bool rd32(const uint8_t *ram, uint32_t addr, uint32_t &v)
    {
        if (!ram || addr < 0x1000u || addr + 4u > PS2_RAM_SIZE)
            return false;
        std::memcpy(&v, ram + addr, 4u);
        return true;
    }
    int ujActiveFps(); // abaixo
    bool jkpStepNow()
    {
        static uint64_t s_frame = ~0ull, s_since = 0;
        const uint64_t f = g_ps2GameFrames.load(std::memory_order_relaxed);
        if (f != s_frame)
        {
            s_frame = f;
            s_since = g_un5FpsVsyncTick;
        }
        else if (g_un5FpsVsyncTick - s_since > 8u)
            return true;
        return (f & ((1u << g_un5FpsShift) - 1u)) == 0u;
    }
}
