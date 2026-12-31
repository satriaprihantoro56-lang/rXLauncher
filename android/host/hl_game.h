#pragma once
#include <atomic>
#include <cstdint>
#include <string>

namespace hl_game
{
    extern std::atomic<int> g_paused;
    extern std::atomic<float> g_cameraXScale;
    extern std::atomic<bool> g_want120; // the menu's FPS setting is 120
    extern std::atomic<bool> g_want60; // the menu's FPS setting is 60 or higher
    extern std::atomic<uint32_t> g_vsync;

    extern bool (*g_nativeOn)();
    extern void (*g_wideCameraOut)(bool wide);
    extern void (*g_stretchOut)(bool on); // layar hasil: tarik penuh
    extern void (*g_liveFight)(bool live);
    int divider();

    int scene();
    bool inFightDeterministic();
    extern std::atomic<bool> g_unlockAll;
    extern std::atomic<bool> g_textId;
    extern std::atomic<bool> g_appIndo; // the app language, not the game's
    extern std::atomic<bool> g_specialOn;
    extern std::atomic<uint32_t> g_specialMask;
    extern std::atomic<int> g_mashPercent;
    extern std::atomic<bool> g_menuOnline;
    extern std::atomic<int> g_onlineMenu;
    extern std::atomic<int> g_p1CharId;
    extern std::atomic<int> g_p2CharId;
    extern std::atomic<int> g_fightCount;
    extern std::atomic<int> g_lastWinFight;
    extern std::atomic<int> g_lastWinner;
    int overlay();
    int menuTap(float nx, float ny);

    extern void (*g_gsDump)(const char *base, int frames);
    extern std::string g_gsDumpDir;
    extern std::string g_vifDumpDir;
}
