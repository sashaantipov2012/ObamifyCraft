#version 330
#extension GL_ARB_separate_shader_objects : require

// Inverts permTex[dst] = src into dstTex[src] = dstNorm (packed 16-bit RGBA8)
// using 1 instanced draw call of 1-texel quads (zero gl_PointSize Vulkan quirks!).

uniform sampler2D PermSampler;

layout(std140) uniform InvertParams {
    vec4 GridInfo; // x = gridW, y = gridH, z = 0, w = 0
};

layout(location = 0) flat out vec4 vPackedDst;

ivec2 unpackU16Pair(vec4 c) {
    int r = int(floor(c.r * 255.0 + 0.5));
    int g = int(floor(c.g * 255.0 + 0.5));
    int b = int(floor(c.b * 255.0 + 0.5));
    int a = int(floor(c.a * 255.0 + 0.5));
    return ivec2(r | (g << 8), b | (a << 8));
}

vec4 packU16Pair(int a, int b) {
    int ax = clamp(a, 0, 65535);
    int by = clamp(b, 0, 65535);
    return vec4(
        float(ax & 255) / 255.0,
        float((ax >> 8) & 255) / 255.0,
        float(by & 255) / 255.0,
        float((by >> 8) & 255) / 255.0
    );
}

const vec2 CORNERS[6] = vec2[6](
    vec2(-1.0, -1.0),
    vec2( 1.0, -1.0),
    vec2(-1.0,  1.0),
    vec2(-1.0,  1.0),
    vec2( 1.0, -1.0),
    vec2( 1.0,  1.0)
);

void main() {
    int gw = int(GridInfo.x + 0.5);
    vec2 gridSize = vec2(GridInfo.x, GridInfo.y);
    int dstIdx = gl_InstanceIndex;
    int dstX = dstIdx % gw;
    int dstY = dstIdx / gw;

    vec2 dstUv = (vec2(dstX, dstY) + 0.5) / gridSize;
    ivec2 src = unpackU16Pair(textureLod(PermSampler, dstUv, 0.0));

    // Place a 1-texel quad strictly covering texel (src.x, src.y)
    vec2 srcCenter = (vec2(src) + 0.5) / gridSize;
    vec2 halfTexel = vec2(0.49) / gridSize;
    vec2 uv = srcCenter + CORNERS[gl_VertexIndex] * halfTexel;
    vec2 ndc = uv * 2.0 - 1.0;

    gl_Position = vec4(ndc, 0.5, 1.0);

    int packedX = int(floor(clamp(dstUv.x, 0.0, 1.0) * 65535.0 + 0.5));
    int packedY = int(floor(clamp(dstUv.y, 0.0, 1.0) * 65535.0 + 0.5));
    vPackedDst = packU16Pair(packedX, packedY);
}
