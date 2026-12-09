#version 330
#extension GL_ARB_separate_shader_objects : require

// 1-Pass Instanced Hardware Depth-Cone Voronoi Vertex Shader (v4, Zero JFA!).
// Untouched background cells are vertex-culled completely so everything outside
// Obama renders 100% natively from the base world pass with zero extra overdraw!

uniform sampler2D PosSampler;
uniform sampler2D DstSampler;
uniform sampler2D SeedColorSampler;

layout(std140) uniform ConeParams {
    vec4 GridRender; // x = gridW, y = gridH, z = renderW, w = renderH
    vec4 Radii;      // x = movedHalfR, y = settledHalfR, z = invMaxDistSq, w = 0
};

layout(location = 0) out vec2 vOffsetPx;
layout(location = 1) flat out vec3 vColor;

vec2 unpackNorm16(vec4 c) {
    float r = floor(c.r * 255.0 + 0.5);
    float g = floor(c.g * 255.0 + 0.5);
    float b = floor(c.b * 255.0 + 0.5);
    float a = floor(c.a * 255.0 + 0.5);
    return vec2(r + g * 256.0, b + a * 256.0) / 65535.0;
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
    int gw = int(GridRender.x + 0.5);
    vec2 gridSize = vec2(GridRender.x, GridRender.y);
    vec2 renderSize = vec2(GridRender.z, GridRender.w);

    int iid = gl_InstanceIndex;
    int gx = iid % gw;
    int gy = iid / gw;
    vec2 cellUv = (vec2(gx, gy) + 0.5) / gridSize;

    vec2 srcPos = cellUv * renderSize;
    vec2 curPos = unpackNorm16(textureLod(PosSampler, cellUv, 0.0)) * renderSize;
    vec2 dstPos = unpackNorm16(textureLod(DstSampler, cellUv, 0.0)) * renderSize;

    vec2 movedNow = curPos - srcPos;
    vec2 movedDst = dstPos - srcPos;
    bool untouched = (dot(movedNow, movedNow) < 0.25) && (dot(movedDst, movedDst) < 0.25);
    if (untouched) {
        // Cull outside clip space: 0 fragments rasterized, native world shows cleanly!
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        vOffsetPx = vec2(0.0);
        vColor = vec3(0.0);
        return;
    }

    vec2 toDst = dstPos - curPos;
    bool settled = dot(toDst, toDst) < 0.64;
    float halfR = settled ? Radii.y : Radii.x;

    vec2 offsetPx = CORNERS[gl_VertexIndex] * halfR;
    vec2 screenPx = curPos + offsetPx;
    vec2 ndc = (screenPx / renderSize) * 2.0 - 1.0;

    gl_Position = vec4(ndc, 0.5, 1.0);
    vOffsetPx = offsetPx;
    vColor = textureLod(SeedColorSampler, cellUv, 0.0).rgb;
}
