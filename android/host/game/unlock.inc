    void unlockEverything()
    {
        const uint32_t save = read32(kSavePointer);
        if (save < 0x100000u || save > 0x1F00000u)
            return;
        uint8_t *const state = g_rdram + save;
        if ((state[kSaveMatrix] & 3u) != 3u)
            return;
        std::memset(state + kSaveMatrix, 0xFF, kSaveMatrixBytes);
        std::memset(state + kSaveRoster, 3, 0x968u - kSaveRoster);
        std::memset(state + 0x968u, 0xFF, 8u);
        std::memset(state + 0x970u, 3, 0x20u);
        for (uint32_t i = kSaveTables; i < kSaveTablesEnd; ++i)
            if (state[i] < 3u)
                state[i] = 3u;
        std::memset(state + 0xDF4u, 0xFF, 4u);
        for (uint32_t i = 0x130Cu; i < 0x138Cu; ++i)
            if (state[i] < 3u)
                state[i] = 3u;
        const uint32_t maxRyo = 99999999u;
        std::memcpy(state + 0x34u, &maxRyo, 4);
        uint32_t progress;
        std::memcpy(&progress, state + kSaveProgress, 4);
        if (progress < kSaveProgressMax)
        {
            progress = kSaveProgressMax;
            std::memcpy(state + kSaveProgress, &progress, 4);
        }
        constexpr uint32_t kSaveStoryProgress = 0x1C5Cu;
        uint32_t storyProg;
        std::memcpy(&storyProg, state + kSaveStoryProgress, 4);
        if (storyProg < kSaveProgressMax)
        {
            storyProg = kSaveProgressMax;
            std::memcpy(state + kSaveStoryProgress, &storyProg, 4);
        }
    }

    PS2Runtime::RecompiledFunction g_inputOriginal = nullptr;

    constexpr uint32_t kPadRead = 0x113910u, kFighterInput = 0x21E660u, kSequenceStep = 0x36E690u, kPromptPressed = 0x6C99B0u;
    constexpr uint32_t kPadCurrent = 0x64u, kPadPressed = 0x68u, kPadRepeat = 0x70u;
    constexpr uint32_t kFighterAction = 0x18Eu, kFighterController = 0x24u, kFighterKind = 0x60u, kFighterChakra = 0x70u, kFighterWord = 0x338u;
    constexpr uint32_t kFighterMove = 0xA4Cu, kFighterDispute = 0xB00u;
    constexpr uint32_t kMoveOugi = 0x00F00000u;
    constexpr uint32_t kInChakra = 0x08000000u, kInAttack = 0x40001000u, kInDirections = 0xFFFu;
    constexpr uint32_t kPadFace = 0x00F0u, kPadDirections = 0xF000u, kPadCircle = 0x20u;
    constexpr uint32_t kChakraTap = 5u;

    PS2Runtime::RecompiledFunction g_padOriginal = nullptr;
    uint32_t g_fighters[4] = {};
    uint32_t g_padTapped[2] = {};
    uint32_t g_padAdded[2] = {};
    int g_padCredit[2] = {};
    uint32_t g_padSynthetic[2] = {};
    uint32_t g_padSpecialDown[2] = {};
    uint64_t g_padSpecialTick[2] = {};
    uint64_t g_padDirTick[2] = {};
    int g_testTap = 0;
    int g_testCpu = 0;
    uint64_t g_nextCpu = 0u;

