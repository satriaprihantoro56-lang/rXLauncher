#version 450
// Hidden Leaf GS Mandiri (Etapa B1) — Fragment shader PS2 TFX (MODULATE/DECAL/HIGHLIGHT/HIGHLIGHT2),
// FOG, alpha test, dan konversi skala alpha GS (0x80 = 1.0 -> 1.0 pada output warna Vulkan).

layout(binding = 0) uniform sampler2D uTex;

layout(push_constant) uniform GsPush {
    vec2 invTargetSize;
    uint flags;           // bit 0: TME, bit 1: TCC, bit 2: FGE, bit 3: FST, bit 4: alphaTestEnable
    uint tfx;             // 0=MODULATE, 1=DECAL, 2=HIGHLIGHT, 3=HIGHLIGHT2
    vec3 fogColor;        // 0..255
    float alphaRef;       // 0..255 (skala GS)
    uint alphaOp;         // 0=NEVER,1=ALWAYS,2=LESS,3=LEQUAL,4=EQUAL,5=GEQUAL,6=GREATER,7=NOTEQUAL
    uint fba;
} pc;

// Diisi per pipeline (getOrCreatePipeline). Driver membuang cabang yang tidak dipakai, dan
// pipeline tanpa alpha test tidak punya 'discard', sehingga Mali bisa membuang piksel tertutup lebih awal.
layout(constant_id = 0) const bool kTme = false;
layout(constant_id = 1) const bool kTcc = false;
layout(constant_id = 2) const bool kFge = false;
layout(constant_id = 3) const bool kFst = false;
layout(constant_id = 4) const bool kAlphaTest = false; // true hanya jika alphaOp bukan ALWAYS
layout(constant_id = 5) const uint kTfx = 0u;
layout(constant_id = 6) const uint kAlphaOp = 1u;

layout(location = 0) in vec4 inColor;
layout(location = 1) in vec3 inSTQ;
layout(location = 2) in float inFog;

layout(location = 0) out vec4 outFragColor;

bool alphaTestPass(float a, uint op, float ref) {
    if (op == 0u) return false;
    if (op == 1u) return true;
    if (op == 2u) return a < ref;
    if (op == 3u) return a <= ref;
    if (op == 4u) return abs(a - ref) < 0.5;
    if (op == 5u) return a >= ref;
    if (op == 6u) return a > ref;
    if (op == 7u) return abs(a - ref) >= 0.5;
    return true;
}

void main() {
    vec4 col = inColor; // skala 0..255, dengan alpha 128 = 1.0

    if (kTme) {
        vec2 uv = kFst ? inSTQ.xy : (inSTQ.xy / (abs(inSTQ.z) > 1e-8 ? inSTQ.z : 1.0));
        // Tekstur disimpan dengan alpha GS yang sudah dinormalisasi 0..1 oleh upload; kalikan 255 untuk persamaan GS.
        vec4 texel = texture(uTex, uv) * 255.0;
        if (kTfx == 0u) { // MODULATE
            col.rgb = (texel.rgb * col.rgb) / 128.0;
            if (kTcc) col.a = (texel.a * col.a) / 128.0;
        } else if (kTfx == 1u) { // DECAL
            col.rgb = texel.rgb;
            if (kTcc) col.a = texel.a;
        } else if (kTfx == 2u) { // HIGHLIGHT
            col.rgb = (texel.rgb * col.rgb) / 128.0 + vec3(col.a);
            if (kTcc) col.a = texel.a + col.a;
        } else { // HIGHLIGHT2
            col.rgb = (texel.rgb * col.rgb) / 128.0 + vec3(col.a);
            if (kTcc) col.a = texel.a;
        }
    }

    if (kFge) {
        float f = clamp(inFog, 0.0, 1.0);
        col.rgb = col.rgb * f + pc.fogColor * (1.0 - f);
    }

    float aGs = clamp(floor(col.a + 0.5), 0.0, 255.0);
    if (kAlphaTest && !alphaTestPass(aGs, kAlphaOp, pc.alphaRef)) {
        discard;
    }

    if (pc.fba != 0u) {
        aGs = float(uint(aGs) | 0x80u);
    }

    // Output Vulkan: RGB 0..1, Alpha di-scale agar GS 0x80 -> 1.0 pada blending standar.
    outFragColor = vec4(clamp(col.rgb / 255.0, 0.0, 1.0), clamp(aGs / 128.0, 0.0, 1.0));
}
