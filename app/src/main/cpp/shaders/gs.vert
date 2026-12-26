#version 450
layout(location = 0) in vec3 pos;
layout(location = 1) in vec4 color;
layout(location = 2) in vec3 stq;
layout(location = 1) out vec3 vStq;
layout(location = 0) out vec4 vColor;
void main() {
    gl_Position = vec4(pos.xy / vec2(320.0, 224.0) - 1.0, pos.z, 1.0);
    vColor = color;
    vStq = stq;
}
