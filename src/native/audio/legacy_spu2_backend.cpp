#include "audio/audio.h"

#if defined(HL_SEAM_LEGACY_SPU2)
extern void hl_spu2_install();
extern void hl_spu2_pause(bool paused);
#endif

namespace hl::audio
{
    namespace
    {
        class LegacySpu2Backend final : public Backend
        {
        public:
            void install() override
            {
#if defined(HL_SEAM_LEGACY_SPU2)
                hl_spu2_install();
#endif
            }

            void setPaused([[maybe_unused]] bool paused) override
            {
#if defined(HL_SEAM_LEGACY_SPU2)
                hl_spu2_pause(paused);
#endif
            }

            const char *backendName() const override
            {
                return "legacy-armsx2-spu2-sdl3";
            }
        };
    } // namespace

    std::unique_ptr<Backend> makeLegacySpu2Backend()
    {
        return std::make_unique<LegacySpu2Backend>();
    }
} // namespace hl::audio
