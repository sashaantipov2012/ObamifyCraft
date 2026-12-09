#version 330
#extension GL_ARB_separate_shader_objects : require

// Exact symmetric Spu7Nix/obamify bijective pairwise swap pass (zero compute shaders).
// Both partners (A, B) evaluate the exact same ordered pair so swaps are 100% bijective.

uniform sampler2D PermSampler;
uniform sampler2D SeedColorSampler;
uniform sampler2D TargetSampler;

layout(std140) uniform SwapParams {
    vec4 GridStep;   // x = gridW, y = gridH, z = dx, w = dy
    vec4 PhaseProx;  // x = majorAxis (0/1), y = phaseShift, z = proxImportance, w = coordScale
    vec4 Misc;       // x = minImprove, y = 0, z = 0, w = 0
};

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

ivec2 unpackU16Pair(vec4 c) {
    int r = int(floor(c.r * 255.0 + 0.5));
    int g = int(floor(c.g * 255.0 + 0.5));
    int b = int(floor(c.b * 255.0 + 0.5));
    int a = int(floor(c.a * 255.0 + 0.5));
    return ivec2(r | (g << 8), b | (a << 8));
}

float rgbDist255Sq(vec3 a, vec3 b) {
    vec3 d = a - b;
    return dot(d, d);
}

void main() {
    int gw = int(GridStep.x + 0.5);
    int gh = int(GridStep.y + 0.5);
    vec2 invGrid = 1.0 / vec2(GridStep.x, GridStep.y);

    int px = clamp(int(floor(texCoord.x * GridStep.x)), 0, gw - 1);
    int py = clamp(int(floor(texCoord.y * GridStep.y)), 0, gh - 1);

    int dx = int(round(GridStep.z));
    int dy = int(round(GridStep.w));
    int majorAxis = int(PhaseProx.x + 0.5);
    int phaseShift = int(PhaseProx.y + 0.5);

    int s = (majorAxis == 0) ? dx : dy;
    int coord = (majorAxis == 0) ? px : py;
    int rem = (coord + phaseShift) % (2 * s);
    bool isFirst = (rem < s);

    ivec2 posA = isFirst ? ivec2(px, py) : ivec2(px - dx, py - dy);
    ivec2 posB = isFirst ? ivec2(px + dx, py + dy) : ivec2(px, py);

    vec2 uvSelf = (vec2(px, py) + 0.5) * invGrid;
    vec4 selfEntry = texture(PermSampler, uvSelf);

    if (posA.x < 0 || posA.x >= gw || posA.y < 0 || posA.y >= gh ||
        posB.x < 0 || posB.x >= gw || posB.y < 0 || posB.y >= gh) {
        fragColor = selfEntry;
        return;
    }

    vec2 uvA = (vec2(posA) + 0.5) * invGrid;
    vec2 uvB = (vec2(posB) + 0.5) * invGrid;

    vec4 tgtA = texture(TargetSampler, uvA) * 255.0;
    vec4 tgtB = texture(TargetSampler, uvB) * 255.0;

    vec4 entryA = texture(PermSampler, uvA);
    vec4 entryB = texture(PermSampler, uvB);

    ivec2 srcA = unpackU16Pair(entryA);
    ivec2 srcB = unpackU16Pair(entryB);

    // Fast path: skip color fetches & heuristic on untouched background pairs (weight = 0)
    if (tgtA.a < 0.5 && tgtB.a < 0.5 && srcA == posA && srcB == posB) {
        fragColor = selfEntry;
        return;
    }

    vec3 colA = texture(SeedColorSampler, (vec2(srcA) + 0.5) * invGrid).rgb * 255.0;
    vec3 colB = texture(SeedColorSampler, (vec2(srcB) + 0.5) * invGrid).rgb * 255.0;

    float prox = PhaseProx.z;
    float cs = PhaseProx.w;

    vec2 da0 = vec2(srcA - posA) * cs;
    float spA0 = dot(da0, da0) * prox;

    vec2 db0 = vec2(srcB - posB) * cs;
    float spB0 = dot(db0, db0) * prox;

    vec2 da1 = vec2(srcA - posB) * cs;
    float spA1 = dot(da1, da1) * prox;

    vec2 db1 = vec2(srcB - posA) * cs;
    float spB1 = dot(db1, db1) * prox;

    float cA_on_A = rgbDist255Sq(colA, tgtA.rgb) * tgtA.a;
    float cB_on_B = rgbDist255Sq(colB, tgtB.rgb) * tgtB.a;
    float cB_on_A = rgbDist255Sq(colB, tgtA.rgb) * tgtA.a;
    float cA_on_B = rgbDist255Sq(colA, tgtB.rgb) * tgtB.a;

    float dColor = (cA_on_A + cB_on_B) - (cB_on_A + cA_on_B);
    float dSpatial = (spA0 * spA0 + spB0 * spB0) - (spA1 * spA1 + spB1 * spB1);

    bool doSwap = (dColor + dSpatial) > Misc.x;
    if (doSwap) {
        fragColor = isFirst ? entryB : entryA;
    } else {
        fragColor = selfEntry;
    }
}
