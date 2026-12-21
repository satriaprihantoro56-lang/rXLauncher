// hlgs: tipos compartilhados entre o front-end do GS (decodifica GIF, mantém estado) e os backends (desenham).
#pragma once
#include <cstdint>

namespace hlgs
{
    enum class Prim : uint8_t { Point = 0, Line, LineStrip, Triangle, TriStrip, TriFan, Sprite, Invalid };
    // Depois da expansão: o backend só vê listas de pontos, linhas, triângulos e sprites.
    enum class DrawKind : uint8_t { Point, Line, Triangle, Sprite };

    struct Vertex
    {
        int32_t x = 0, y = 0;     // 12.4 sem sinal, como escrito (ainda sem XYOFFSET)
        uint32_t z = 0;
        uint8_t r = 0, g = 0, b = 0, a = 0;
        float q = 1.0f, s = 0.0f, t = 0.0f;
        uint16_t u = 0, v = 0;    // 12.4
        uint8_t fog = 0;
    };

    struct PrimAttr
    {
        bool iip = false, tme = false, fge = false, abe = false, aa1 = false, fst = false, ctxt = false, fix = false;
    };

    // Registradores 64 bits crus; os campos saem de hlgs::bits() (ver hlgs_regs.h).
    struct Context
    {
        uint64_t tex0 = 0, tex1 = 0, clamp = 0, miptbp1 = 0, miptbp2 = 0, xyoffset = 0, scissor = 0, alpha = 0,
                 test = 0, fba = 0, frame = 0, zbuf = 0;
    };

    struct Env
    {
        uint64_t prmodecont = 1, prmode = 0, texclut = 0, scanmsk = 0, texa = 0, fogcol = 0, dimx = 0, dthe = 0,
                 colclamp = 0, pabe = 0;
        Context ctx[2];
    };

    // Um lote de primitivas com o mesmo estado. `verts` vale só durante a chamada.
    struct DrawCall
    {
        DrawKind kind = DrawKind::Triangle;
        PrimAttr attr;
        uint64_t primReg = 0;          // o PRIM cru atual (tipo + atributos)
        const Env *env = nullptr;
        const Context *ctx = nullptr;  // o contexto escolhido por attr.ctxt
        const Vertex *verts = nullptr;
        uint32_t vertexCount = 0;      // primCount * (1, 2, 3 ou 2)
        uint32_t primCount = 0;
    };

    struct Transfer
    {
        uint32_t sbp = 0, sbw = 0, spsm = 0, ssax = 0, ssay = 0;
        uint32_t dbp = 0, dbw = 0, dpsm = 0, dsax = 0, dsay = 0;
        uint32_t dir = 0;              // TRXPOS.DIR
        uint32_t rrw = 0, rrh = 0;
        uint32_t psm = 0;              // PSM do lado do host (dpsm no upload, spsm no download)
        uint64_t bytes = 0;            // bytes úteis do lado do host (sem o preenchimento do GIF)
    };

    // Registradores privilegiados (bloco de 8 KB do stream, base 0x12000000).
    struct PrivRegs
    {
        uint64_t pmode = 0, smode1 = 0, smode2 = 0, dispfb1 = 0, display1 = 0, dispfb2 = 0, display2 = 0, bgcolor = 0;
        bool en1() const { return pmode & 1u; }
        bool en2() const { return (pmode >> 1) & 1u; }
    };
} // namespace hlgs
