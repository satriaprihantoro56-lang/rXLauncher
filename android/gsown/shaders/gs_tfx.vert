#version 450
// Hidden Leaf GS Mandiri (Etapa B1) — Vertex shader untuk primitif PS2 (sudah diekspansi hlgs_vertex.cpp).
// Koordinat masuk dalam piksel layar (sudah dikurangi XYOFFSET); warna dalam skala GS (128.0 = 1.0).

layout(location = 0) in vec2 inPos;
layout(location = 1) in float inZ;
layout(location = 2) in vec4 inColor;
layout(location = 3) in vec3 inSTQ;
layout(location = 4) in float inFog;

layout(push_constant) uniform GsPush {
    vec2 invTargetSize;   // (1.0 / width, 1.0 / height)
    uint flags;           // bit 0: TME, bit 1: TCC, bit 2: FGE, bit 3: FST, bit 4: alphaTestEnable
    uint tfx;             // 0=MODULATE, 1=DECAL, 2=HIGHLIGHT, 3=HIGHLIGHT2
    vec3 fogColor;        // 0..255
    float alphaRef;       // 0..255 (skala GS)
    uint alphaOp;         // 0=NEVER,1=ALWAYS,2=LESS,3=LEQUAL,4=EQUAL,5=GEQUAL,6=GREATER,7=NOTEQUAL
    uint fba;             // 1 jika FBA bit diset
} pc;

layout(location = 0) out vec4 outColor;
layout(location = 1) out vec3 outSTQ;
layout(location = 2) out float outFog;

void main() {
    vec2 ndc = inPos * pc.invTargetSize * 2.0 - 1.0;
    // Z GS: semakin besar semakin dekat (reverse-Z), dipetakan ke [0, 1] untuk Vulkan depth range.
    float zNorm = clamp(inZ / 4294967295.0, 0.0, 1.0);
    gl_Position = vec4(ndc.x, ndc.y, zNorm, 1.0);
    outColor = inColor;
    outSTQ = inSTQ;
    outFog = inFog;
}
