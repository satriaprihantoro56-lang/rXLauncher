#pragma once
#include <cstdint>
#include <cstdio>

namespace hl_survey
{
    struct Key
    {
        uint64_t frame = 0;
        uint64_t test = 0;
        uint64_t tex0 = 0;
        uint32_t prim = 0;
    };

    inline Key makeKey(uint64_t frame, uint64_t test, uint64_t tex0, uint32_t prim)
    {
        return Key{frame, test, tex0, prim};
    }

    class Survey
    {
    public:
        void add(const Key &, uint64_t count = 1) { m_count += count; }
        bool empty() const { return m_count == 0; }
        void clear() { m_count = 0; }
        void report(std::FILE *, uint64_t, uint32_t) const {}

    private:
        uint64_t m_count = 0;
    };
}
