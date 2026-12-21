#pragma once

#include <memory>

namespace hl::vu1
{
    struct Config
    {
        bool useNominum = false;
        bool useRecompiledBlocks = true;
    };

    class Processor
    {
    public:
        virtual ~Processor() = default;
        virtual void setup(const Config &cfg) = 0;
        virtual const char *backendName() const = 0;
    };

    std::unique_ptr<Processor> makeLegacyNominumProcessor();
} // namespace hl::vu1
