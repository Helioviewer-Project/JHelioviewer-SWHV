#version 300 es

layout(location = 0) in vec4 Vertex;
layout(location = 1) in vec4 Color;

flat out vec4 fragColor;
out vec2 pointOffset;
flat out float pointRadius;

layout(std140) uniform PointBlock {
    mat4 mvp;
    vec2 pixelToNdc;
    float factor;
    float padding0;
} point;

const vec2 corners[4] = vec2[4](
    vec2(-1.0, -1.0),
    vec2( 1.0, -1.0),
    vec2(-1.0,  1.0),
    vec2( 1.0,  1.0)
);

void main(void) {
    float rawRadius = 0.5 * Vertex.w * point.factor;
    if (!(rawRadius > 0.0) || Color.a <= 0.0) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }

    vec4 clip = point.mvp * vec4(Vertex.xyz, 1.0);

    // Keep sub-pixel points above sqrt(0.5) px so markers centered on pixel corners remain visible.
    float radius = max(rawRadius, 1.0);
    vec2 corner = corners[gl_VertexID];
    pointOffset = corner * radius;
    pointRadius = radius;
    fragColor = Color;

    vec2 offsetNdc = pointOffset * point.pixelToNdc;
    gl_Position = vec4(clip.xy + offsetNdc * clip.w, clip.zw);
}
