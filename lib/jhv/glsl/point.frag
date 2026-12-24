#version 300 es

precision highp float;

in vec4 fragColor;
out vec4 outColor;

uniform bool opaquePass;

void main(void) {
    vec2 coord = 2.0 * gl_PointCoord - vec2(1.0);
    float radius2 = dot(coord, coord);
    float radius = sqrt(radius2);
    float delta = max(fwidth(radius), 1e-6);

    if (radius2 > 1.0)
        discard;

    float coverage = 1.0 - smoothstep(1.0 - delta, 1.0, radius);
    if (coverage <= 0.0)
        discard;

    bool opaqueCore = min(fragColor.a, coverage) >= 1.0;
    if (opaqueCore != opaquePass)
        discard;

    outColor = fragColor * coverage;
}
