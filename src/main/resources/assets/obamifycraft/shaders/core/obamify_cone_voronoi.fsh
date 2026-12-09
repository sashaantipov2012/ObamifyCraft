#version 330
#extension GL_ARB_separate_shader_objects : require

// 1-Pass Instanced Hardware Depth-Cone Voronoi Fragment Shader (v4).
// Ultra-lean: zero texture fetches! Hardware LESS picks the exact nearest Voronoi seed.

layout(std140) uniform ConeParams {
    vec4 GridRender; // x = gridW, y = gridH, z = renderW, w = renderH
    vec4 Radii;      // x = movedHalfR, y = settledHalfR, z = invMaxDistSq, w = 0
};

layout(location = 0) in vec2 vOffsetPx;
layout(location = 1) flat in vec3 vColor;

layout(location = 0) out vec4 fragColor;

void main() {
    float d2 = dot(vOffsetPx, vOffsetPx);
    gl_FragDepth = clamp(d2 * Radii.z, 0.0, 0.9998);
    fragColor = vec4(vColor, 1.0);
}
