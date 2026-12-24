#version 300 es

precision highp float;

flat in vec4 fragColor;
in vec2 pointOffset;
flat in float pointRadius;
out vec4 outColor;

uniform bool opaquePass;

void main(void) {
    float coverage = 1.0 - smoothstep(pointRadius - 1.0, pointRadius, length(pointOffset));
    if (coverage <= 0.0)
        discard;

    bool opaqueCore = min(fragColor.a, coverage) >= 1.0;
    if (opaqueCore != opaquePass)
        discard;

    outColor = fragColor * coverage;
}
