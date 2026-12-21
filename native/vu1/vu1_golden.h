#pragma once

#include "vu1/vu1_skin.h"

#include <cstddef>
#include <cstdint>

namespace hl::vu1::golden
{
    struct DiffReport
    {
        bool ok = true;
        size_t firstMismatchIndex = 0;
        char component = '?';
        float expected = 0.0f;
        float actual = 0.0f;
        float maxAbsDelta = 0.0f;
        size_t mismatchCount = 0;
    };

    // Compares a native VU1 vertex output buffer against a reference (Nominum / PCSX2) dump.
    DiffReport compareVec4Buffer(const math::Vec4 *ref, const math::Vec4 *actual, size_t count, float epsilon);
} // namespace hl::vu1::golden
