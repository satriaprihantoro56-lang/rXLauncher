#version 450
layout(location = 0) in vec2 inUV;
layout(location = 0) out vec4 outColor;

layout(binding = 0) uniform sampler2D uCurFrame;
layout(binding = 1) uniform sampler2D uPrevFrame;

layout(push_constant) uniform PostPush {
    vec2 invTexSize;    // (1.0 / width, 1.0 / height)
    uint filterMode;    // 0=Bilinear, 1=Sharp, 2=FXAA, 3=CAS
    float blendPrev;    // 0.0 = current frame only, >0.0 = blend with previous frame (ZeroFG)
    float sharpness;    // CAS sharpness 0.0..1.0
} pc;

float luma(vec3 c) {
    return dot(c, vec3(0.299, 0.587, 0.114));
}

vec3 sampleSharp(vec2 uv) {
    vec2 texSize = 1.0 / pc.invTexSize;
    vec2 texel = uv * texSize;
    vec2 f = fract(texel - 0.5);
    vec2 sharpened = (floor(texel - 0.5) + 0.5 + clamp((f - 0.5) * 4.0 + 0.5, 0.0, 1.0)) * pc.invTexSize;
    return texture(uCurFrame, sharpened).rgb;
}

vec3 sampleFxaa(vec2 uv) {
    vec2 d = pc.invTexSize;
    vec3 c  = texture(uCurFrame, uv).rgb;
    vec3 nw = texture(uCurFrame, uv + vec2(-d.x, -d.y)).rgb;
    vec3 ne = texture(uCurFrame, uv + vec2( d.x, -d.y)).rgb;
    vec3 sw = texture(uCurFrame, uv + vec2(-d.x,  d.y)).rgb;
    vec3 se = texture(uCurFrame, uv + vec2( d.x,  d.y)).rgb;

    float lC  = luma(c);
    float lNW = luma(nw);
    float lNE = luma(ne);
    float lSW = luma(sw);
    float lSE = luma(se);

    float lMin = min(lC, min(min(lNW, lNE), min(lSW, lSE)));
    float lMax = max(lC, max(max(lNW, lNE), max(lSW, lSE)));

    vec2 dir;
    dir.x = -((lNW + lNE) - (lSW + lSE));
    dir.y =  ((lNW + lSW) - (lNE + lSE));

    float dirReduce = max((lNW + lNE + lSW + lSE) * 0.03125, 1.0 / 128.0);
    float rcpDirMin = 1.0 / (min(abs(dir.x), abs(dir.y)) + dirReduce);
    dir = clamp(dir * rcpDirMin, vec2(-8.0), vec2(8.0)) * d;

    vec3 rgbA = 0.5 * (
        texture(uCurFrame, uv + dir * (1.0 / 3.0 - 0.5)).rgb +
        texture(uCurFrame, uv + dir * (2.0 / 3.0 - 0.5)).rgb
    );
    vec3 rgbB = rgbA * 0.5 + 0.25 * (
        texture(uCurFrame, uv + dir * -0.5).rgb +
        texture(uCurFrame, uv + dir *  0.5).rgb
    );
    float lB = luma(rgbB);
    return (lB < lMin || lB > lMax) ? rgbA : rgbB;
}

vec3 sampleCas(vec2 uv) {
    vec2 d = pc.invTexSize;
    vec3 c = texture(uCurFrame, uv).rgb;
    vec3 n = texture(uCurFrame, uv + vec2(0.0, -d.y)).rgb;
    vec3 s = texture(uCurFrame, uv + vec2(0.0,  d.y)).rgb;
    vec3 w = texture(uCurFrame, uv + vec2(-d.x, 0.0)).rgb;
    vec3 e = texture(uCurFrame, uv + vec2( d.x, 0.0)).rgb;

    vec3 mn = min(c, min(min(n, s), min(w, e)));
    vec3 mx = max(c, max(max(n, s), max(w, e)));
    vec3 amp = clamp(min(mn, 1.0 - mx) / max(mx, vec3(1e-5)), 0.0, 1.0);
    float peak = -1.0 / mix(8.0, 5.0, clamp(pc.sharpness, 0.0, 1.0));
    vec3 weight = sqrt(amp) * peak;
    vec3 num = c + (n + s + w + e) * weight;
    vec3 den = vec3(1.0) + 4.0 * weight;
    return clamp(num / max(den, vec3(1e-5)), 0.0, 1.0);
}

void main() {
    vec3 cur;
    if (pc.filterMode == 1u) {
        cur = sampleSharp(inUV);
    } else if (pc.filterMode == 2u) {
        cur = sampleFxaa(inUV);
    } else if (pc.filterMode == 3u) {
        cur = sampleCas(inUV);
    } else {
        cur = texture(uCurFrame, inUV).rgb;
    }

    if (pc.blendPrev > 0.001) {
        vec3 prev = texture(uPrevFrame, inUV).rgb;
        cur = mix(cur, prev, clamp(pc.blendPrev, 0.0, 0.85));
    }
    outColor = vec4(cur, 1.0);
}
