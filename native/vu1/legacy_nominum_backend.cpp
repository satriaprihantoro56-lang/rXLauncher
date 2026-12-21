#include "vu1/vu1.h"

#include <cstdlib>

#if defined(HL_SEAM_LEGACY_VU1)
namespace hl_nominum_vu1
{
    void setup();
}
#endif

namespace hl::vu1
{
    namespace
    {
        class LegacyNominumProcessor final : public Processor
        {
        public:
            void setup(const Config &cfg) override
            {
                m_cfg = cfg;
#if defined(HL_SEAM_LEGACY_VU1)
                setenv("NOMINUM_VU1", cfg.useNominum ? "1" : "0", 1);
                setenv("NOMINUM_VU1_REC", cfg.useRecompiledBlocks ? "1" : "0", 1);
                hl_nominum_vu1::setup();
#endif
            }

            const char *backendName() const override
            {
                return m_cfg.useNominum ? "nominum-vu1" : "runtime-vu1";
            }

        private:
            Config m_cfg{};
        };
    } // namespace

    std::unique_ptr<Processor> makeLegacyNominumProcessor()
    {
        return std::make_unique<LegacyNominumProcessor>();
    }
} // namespace hl::vu1
