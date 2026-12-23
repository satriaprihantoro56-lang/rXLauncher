#include "hlgs_vertex.h"
#include <algorithm>
#include <cmath>

namespace hlgs
{
    namespace
    {
        inline GpuVertex toGpu(const Vertex &v, const DrawParams &p)
        {
            GpuVertex g;
            g.x = static_cast<float>(v.x) / 16.0f - p.offsetX;
            g.y = static_cast<float>(v.y) / 16.0f - p.offsetY;
            g.z = static_cast<float>(v.z);
            g.r = static_cast<float>(v.r);
            g.g = static_cast<float>(v.g);
            g.b = static_cast<float>(v.b);
            g.a = static_cast<float>(v.a);
            if (p.key.fst)
            {
                g.s = (static_cast<float>(v.u) / 16.0f) / static_cast<float>(p.tex.w);
                g.t = (static_cast<float>(v.v) / 16.0f) / static_cast<float>(p.tex.h);
                g.q = 1.0f;
            }
            else
            {
                g.s = std::isfinite(v.s) ? v.s : 0.0f;
                g.t = std::isfinite(v.t) ? v.t : 0.0f;
                g.q = (!std::isfinite(v.q) || std::fabs(v.q) < 1e-6f) ? 1.0f : v.q;
            }
            g.fog = static_cast<float>(v.fog) / 255.0f;
            return g;
        }
    } // namespace

    void expandVertices(const DrawCall &call, const DrawParams &params, std::vector<GpuVertex> &out)
    {
        out.clear();
        if (!call.verts || call.vertexCount == 0)
            return;

        if (call.kind == DrawKind::Sprite)
        {
            out.reserve((call.vertexCount / 2u) * 6u);
            for (uint32_t i = 0; i + 1u < call.vertexCount; i += 2u)
            {
                const GpuVertex a = toGpu(call.verts[i], params);
                const GpuVertex b = toGpu(call.verts[i + 1u], params);
                // Sprite GS bersifat flat-shaded: warna, Z, dan fog selalu mengikuti vertex ke-2 (provoking vertex).
                GpuVertex v0{a.x, a.y, b.z, b.r, b.g, b.b, b.a, a.s, a.t, a.q, b.fog};
                GpuVertex v1{b.x, a.y, b.z, b.r, b.g, b.b, b.a, b.s, a.t, b.q, b.fog};
                GpuVertex v2{a.x, b.y, b.z, b.r, b.g, b.b, b.a, a.s, b.t, a.q, b.fog};
                GpuVertex v3{b.x, b.y, b.z, b.r, b.g, b.b, b.a, b.s, b.t, b.q, b.fog};
                out.push_back(v0);
                out.push_back(v1);
                out.push_back(v2);
                out.push_back(v1);
                out.push_back(v3);
                out.push_back(v2);
            }
            return;
        }

        out.reserve(call.vertexCount);
        for (uint32_t i = 0; i < call.vertexCount; ++i)
            out.push_back(toGpu(call.verts[i], params));

        // Flat shading (IIP = 0): warna setiap primitif mengikuti vertex terakhir (provoking vertex GS).
        if (!call.attr.iip)
        {
            const uint32_t step = (call.kind == DrawKind::Triangle) ? 3u : (call.kind == DrawKind::Line ? 2u : 1u);
            if (step > 1u)
            {
                for (size_t i = 0; i + step <= out.size(); i += step)
                {
                    const GpuVertex &prov = out[i + step - 1u];
                    for (uint32_t j = 0; j + 1u < step; ++j)
                    {
                        out[i + j].r = prov.r;
                        out[i + j].g = prov.g;
                        out[i + j].b = prov.b;
                        out[i + j].a = prov.a;
                    }
                }
            }
        }
    }

    bool clampScissor(const ScissorRect &sc, int32_t w, int32_t h, ScissorRect &out)
    {
        if (w <= 0 || h <= 0)
            return false;
        out.x0 = std::max<int32_t>(0, sc.x0);
        out.y0 = std::max<int32_t>(0, sc.y0);
        // SLES-55605 sets a 0..511 scissor but lays its picture out 640 wide: don't cut it there.
        const int32_t right = (sc.x0 == 0 && sc.x1 == 511) ? 639 : sc.x1;
        out.x1 = std::min<int32_t>(w - 1, right);
        out.y1 = std::min<int32_t>(h - 1, sc.y1);
        return !out.empty();
    }
} // namespace hlgs
