#include "vu1/vu1_golden.h"

#include <cmath>

namespace hl::vu1::golden
{
    DiffReport compareVec4Buffer(const math::Vec4 *ref, const math::Vec4 *actual, size_t count, float epsilon)
    {
        DiffReport r{};
        if (ref == nullptr || actual == nullptr)
        {
            r.ok = (ref == actual);
            return r;
        }
        auto check = [&](size_t idx, char comp, float e, float a) {
            const float d = std::fabs(e - a);
            if (d > r.maxAbsDelta)
                r.maxAbsDelta = d;
            if (d > epsilon)
            {
                if (r.ok)
                {
                    r.ok = false;
                    r.firstMismatchIndex = idx;
                    r.component = comp;
                    r.expected = e;
                    r.actual = a;
                }
                ++r.mismatchCount;
            }
        };
        for (size_t i = 0; i < count; ++i)
        {
            check(i, 'x', ref[i].x, actual[i].x);
            check(i, 'y', ref[i].y, actual[i].y);
            check(i, 'z', ref[i].z, actual[i].z);
            check(i, 'w', ref[i].w, actual[i].w);
        }
        return r;
    }
} // namespace hl::vu1::golden
