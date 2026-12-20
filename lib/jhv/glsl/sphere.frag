#version 300 es

precision highp float;

out vec4 outColor;
in vec2 viewPosition;

// Must match screen.vert.
layout(std140) uniform ScreenBlock {
    mat4 inverseMVP;
    vec4 mapBounds;
    vec2 latiOrigin;
    float iaspect;
    float padding0;
    vec4 warp;
} screen;

const vec4 black = vec4(0, 0, 0, 1);

float getDepth(const float viewZ) {
    return 0.5 * (1. + viewZ / screen.inverseMVP[2][2]);
}

void main(void) {
    float radius2 = dot(viewPosition, viewPosition);
    if (radius2 > 1.)
        discard;
    gl_FragDepth = getDepth(sqrt(1. - radius2));

    outColor = black;
}
