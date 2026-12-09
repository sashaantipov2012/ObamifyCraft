#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) flat in vec4 vPackedDst;
layout(location = 0) out vec4 fragColor;

void main() {
    fragColor = vPackedDst;
}
