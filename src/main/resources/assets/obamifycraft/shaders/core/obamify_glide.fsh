#version 330
#extension GL_ARB_separate_shader_objects : require

// Zero-fluid, zero-neighbor, unconditionally stable Curl-Swirl Exponential Glide (v4).

uniform sampler2D PosSampler;
uniform sampler2D DstSampler;

layout(std140) uniform GlideParams {
    vec4 GridRender; // x = gridW, y = gridH, z = renderW, w = renderH
    vec4 Motion;     // x = progress [0..1], y = alpha (1 - exp(-rate*dt)), z = swirlAmpPx, w = cinematic (0/1)
};

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

vec2 unpackNorm16(vec4 c) {
    float r = floor(c.r * 255.0 + 0.5);
    float g = floor(c.g * 255.0 + 0.5);
    float b = floor(c.b * 255.0 + 0.5);
    float a = floor(c.a * 255.0 + 0.5);
    return vec2(r + g * 256.0, b + a * 256.0) / 65535.0;
}

vec4 packNorm16(vec2 uv) {
    int ix = int(floor(clamp(uv.x, 0.0, 1.0) * 65535.0 + 0.5));
    int iy = int(floor(clamp(uv.y, 0.0, 1.0) * 65535.0 + 0.5));
    return vec4(
        float(ix & 255) / 255.0,
        float((ix >> 8) & 255) / 255.0,
        float(iy & 255) / 255.0,
        float((iy >> 8) & 255) / 255.0
    );
}

vec2 coherentSwirl(vec2 srcNorm, vec2 moveVecPx, float ampPx) {
    float ax = srcNorm.x * 9.424778;
    float ay = srcNorm.y * 9.424778;
    vec2 curl = vec2(sin(ay) * cos(ax * 0.65), -cos(ax) * sin(ay * 0.65));
    vec2 perp = vec2(-moveVecPx.y, moveVecPx.x) * 0.24;
    return perp + curl * ampPx;
}

void main() {
    int gw = int(GridRender.x + 0.5);
    int gh = int(GridRender.y + 0.5);
    int gx = clamp(int(floor(texCoord.x * GridRender.x)), 0, gw - 1);
    int gy = clamp(int(floor(texCoord.y * GridRender.y)), 0, gh - 1);

    vec2 gridSize = vec2(GridRender.x, GridRender.y);
    vec2 renderSize = vec2(GridRender.z, GridRender.w);
    vec2 cellUv = (vec2(gx, gy) + 0.5) / gridSize;

    vec2 srcPos = cellUv * renderSize;
    vec2 curPos = unpackNorm16(texture(PosSampler, cellUv)) * renderSize;
    vec2 dstPos = unpackNorm16(texture(DstSampler, cellUv)) * renderSize;

    vec2 moveVec = dstPos - srcPos;
    float moveDist = length(moveVec);

    // Keep untouched background cells strictly anchored at home
    if (moveDist < 0.25 && length(curPos - srcPos) < 0.25) {
        fragColor = packNorm16(cellUv);
        return;
    }

    float cellSize = 0.5 * (renderSize.x / gridSize.x + renderSize.y / gridSize.y);
    float p = clamp(Motion.x, 0.0, 1.0);
    float easeP = p * p * (3.0 - 2.0 * p);
    float swirlEnv = sin(3.14159265 * p);

    float moveScale = min(1.0, moveDist / max(1.0, cellSize * 2.5));
    vec2 swirl = coherentSwirl(cellUv, moveVec, Motion.z) * (swirlEnv * moveScale);

    vec2 goal = mix(srcPos, dstPos, easeP) + swirl;
    if (Motion.w > 0.5 && p > 0.85) {
        // Cinematic live mode: add a gentle curved arc while cells are actively migrating
        // to new Obama spots, tapering smoothly to 0 as they arrive so Obama stays crisp.
        vec2 toGoal = goal - curPos;
        float distToGoal = length(toGoal);
        float arcScale = min(1.0, distToGoal / max(1.0, cellSize * 10.0));
        vec2 livePerp = vec2(-toGoal.y, toGoal.x) * (0.28 * arcScale);
        goal += livePerp;
    }
    goal = clamp(goal, vec2(0.5), renderSize - vec2(0.5));

    vec2 nextPos = curPos + (goal - curPos) * Motion.y;
    vec2 rem = goal - nextPos;
    if (dot(rem, rem) < 0.04) {
        nextPos = goal;
    }

    fragColor = packNorm16(nextPos / renderSize);
}
