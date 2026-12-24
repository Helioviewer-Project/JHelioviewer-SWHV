#version 300 es

// Each instance is a rectangle, a stroked segment, a ring or a one-pixel trace.
layout(location = 0) in vec4 bounds;
layout(location = 1) in vec4 data;
layout(location = 2) in vec4 tint;
layout(location = 3) in float instanceKind;

uniform vec2 extent;
out vec2 uv;
out vec2 pixel;
flat out vec4 geometry;
flat out vec4 params;
flat out vec4 color;
flat out int kind;

void main() {
    vec2 corner = vec2(gl_VertexID & 1, gl_VertexID >> 1);
    vec2 a = bounds.xy;
    vec2 b = bounds.zw;
    vec2 p = mix(a, b, corner);
    geometry = bounds;
    params = data;
    color = vec4(tint.rgb * tint.a, tint.a);
    uv = mix(data.xy, data.zw, corner);
    kind = int(instanceKind);
    if (kind == 1) {
        // Enclose the major-axis lattice samples, including both endpoints.
        bool steep = abs(b.y - a.y) > abs(b.x - a.x);
        if (steep) {
            a = a.yx;
            b = b.yx;
        }
        if (a.x > b.x) {
            vec2 swap = a;
            a = b;
            b = swap;
        }
        geometry = vec4(a, b);
        params.x = steep ? 1.0 : 0.0;
        float slope = (b.y - a.y) / max(1.0, b.x - a.x);
        float x = mix(a.x, b.x + 1.0, corner.x);
        float y = a.y + 0.5 + (x - a.x - 0.5) * slope;
        float halfWidth = a.y == b.y ? 0.5 : 1.0;
        p = vec2(x, y + mix(-halfWidth, halfWidth, corner.y));
        if (steep) p = p.yx;
    } else if (kind == 2 || kind == 3) {
        float pad = data.x * 0.5 + 1.0;
        p = mix(min(a, b) - pad, max(a, b) + pad, corner);
    }
    pixel = p;
    gl_Position = vec4(p / extent * vec2(2.0, -2.0) + vec2(-1.0, 1.0), 0.0, 1.0);
}
