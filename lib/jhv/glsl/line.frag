#version 300 es

precision highp float;

in vec4 fragColor;
flat in vec2 currPixel;
flat in vec2 segmentTangent;
flat in vec2 prevTangent;
flat in float segmentLength;
flat in int joinFlags;
out vec4 outColor;

layout(std140) uniform LineBlock {
    mat4 mvp;
    vec4 viewport;
    vec2 pixelToNdc;
    float halfWidthPixels;
    float padding0;
} screen;

uniform bool opaquePass;

const float aaPixels = 1.5; // Kept in sync with OPAQUE_CORE_MIN_HALF_WIDTH in GLSLLineShader.java.
const int FLAG_HAS_PREV = 1;
const int FLAG_HAS_FOLLOW = 2;
const int FLAG_SHALLOW_JOIN = 4;

// Shade in framebuffer pixels. Each instance owns one segment body; at the
// start vertex it may also fill the missing round join area. Shallow joins avoid
// double-blending the overlap between neighboring segment strips, while hard
// corners keep that overlap to avoid notches.
float edgeCoverage(float distance) {
    return 1.0 - smoothstep(screen.halfWidthPixels - 0.5 * aaPixels, screen.halfWidthPixels + 0.5 * aaPixels, distance);
}

float cross2(vec2 a, vec2 b) {
    return a.x * b.y - a.y * b.x;
}

void main(void) {
    if (fragColor.a <= 0.0)
        discard;

    vec2 delta = gl_FragCoord.xy - currPixel;
    float along = dot(delta, segmentTangent);
    float across = abs(cross2(segmentTangent, delta));
    float coverageRadius = screen.halfWidthPixels + 0.5 * aaPixels;
    float coverage = (along >= 0.0 && along <= segmentLength) ? edgeCoverage(across) : 0.0;

    if ((joinFlags & FLAG_HAS_PREV) != 0) {
        float prevAlong = -dot(delta, prevTangent);
        float prevAcross = abs(cross2(prevTangent, delta));
        bool inPrevStrip = prevAlong >= 0.0 && prevAcross <= coverageRadius;
        bool inCurrentStrip = along >= 0.0 && across <= coverageRadius;

        if ((joinFlags & FLAG_SHALLOW_JOIN) != 0 && inPrevStrip)
            coverage = 0.0;

        if (!inCurrentStrip && !inPrevStrip)
            coverage = max(coverage, edgeCoverage(length(delta)));
    } else {
        coverage = max(coverage, edgeCoverage(length(delta)));
    }

    if ((joinFlags & FLAG_HAS_FOLLOW) == 0)
        coverage = max(coverage, edgeCoverage(length(delta - segmentLength * segmentTangent)));

    if (coverage <= 0.0)
        discard;

    bool opaqueCore = fragColor.a >= 1.0 && coverage >= 1.0;
    if (opaqueCore != opaquePass)
        discard;

    outColor = fragColor * coverage;
}
