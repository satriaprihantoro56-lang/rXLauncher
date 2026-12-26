#pragma once
#include <cstdint>
#include <vector>
#include "hlgs_types.h"
#include "hlgs_state.h"

namespace hlgs
{
    struct GpuVertex
    {
        float x = 0.0f, y = 0.0f;
        float z = 0.0f;
        float r = 0.0f, g = 0.0f, b = 0.0f, a = 0.0f;
        float s = 0.0f, t = 0.0f, q = 1.0f;
        float fog = 0.0f;
    };

    void expandVertices(const DrawCall &call, const DrawParams &params, std::vector<GpuVertex> &out);

    bool clampScissor(const ScissorRect &sc, int32_t w, int32_t h, ScissorRect &out);
}
