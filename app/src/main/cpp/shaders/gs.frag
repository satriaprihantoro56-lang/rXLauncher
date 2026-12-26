#version 450
layout(location = 0) in vec4 vColor;
layout(location = 1) in vec3 vStq;
layout(set = 0, binding = 0) uniform sampler2D tex;
layout(push_constant) uniform Push { int tcc; int atst; float aref; } pc;
layout(location = 0) out vec4 outColor;
void main() {
    vec4 t = textureProj(tex, vStq);
    vec3 rgb = t.rgb * vColor.rgb * (255.0 / 128.0);
    // a dalam satuan GS (0..255), 128 berarti 1.0
    float a = floor(min((pc.tcc != 0 ? t.a * vColor.a * (255.0 / 128.0) : vColor.a), 1.0) * 255.0 + 0.5);
    float r = pc.aref;
    bool pass = pc.atst == 0 ? false : pc.atst == 2 ? a < r : pc.atst == 3 ? a <= r :
                pc.atst == 4 ? a == r : pc.atst == 5 ? a >= r : pc.atst == 6 ? a > r :
                pc.atst == 7 ? a != r : true;
    if (!pass) discard;
    outColor = vec4(rgb, min(a / 128.0, 1.0));
}
