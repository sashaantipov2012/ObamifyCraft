#version 330
#extension GL_ARB_separate_shader_objects : require

layout(std140) uniform InitParams {
    vec4 GridInfo; // x = gridW, y = gridH, z = mode (0 = identity perm, 1 = home posNorm), w = 0
};

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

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

void main() {
    int gw = int(GridInfo.x + 0.5);
    int gh = int(GridInfo.y + 0.5);
    int gx = clamp(int(floor(texCoord.x * GridInfo.x)), 0, gw - 1);
    int gy = clamp(int(floor(texCoord.y * GridInfo.y)), 0, gh - 1);

    if (GridInfo.z < 0.5) {
        // Identity permutation: dst (gx, gy) -> src (gx, gy)
        fragColor = packU16Pair(gx, gy);
    } else {
        // Home normalized position in [0..65535]
        float nx = (float(gx) + 0.5) / GridInfo.x;
        float ny = (float(gy) + 0.5) / GridInfo.y;
        int px = int(floor(clamp(nx, 0.0, 1.0) * 65535.0 + 0.5));
        int py = int(floor(clamp(ny, 0.0, 1.0) * 65535.0 + 0.5));
        fragColor = packU16Pair(px, py);
    }
}
