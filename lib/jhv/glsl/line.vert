#version 300 es

layout(location = 0) in vec4 PrevVertex;
layout(location = 1) in vec4 PrevColor;
layout(location = 2) in vec4 CurrVertex;
layout(location = 3) in vec4 CurrColor;
layout(location = 4) in vec4 NextVertex;
layout(location = 5) in vec4 NextColor;
layout(location = 6) in vec4 FollowColor;
out vec4 fragColor;
flat out vec2 currPixel;
flat out vec2 segmentTangent;
flat out vec2 prevTangent;
flat out float segmentLength;
flat out int joinFlags;

layout(std140) uniform LineBlock {
    mat4 mvp;
    vec4 viewport;
    vec2 pixelToNdc;
    float halfWidthPixels;
    float padding0;
} screen;

const float dir[2] = float[2](1.0, -1.0);
const int FLAG_HAS_PREV = 1;
const int FLAG_HAS_FOLLOW = 2;
const int FLAG_SHALLOW_JOIN = 4;

// The fragment shader computes the exact stroke and join coverage. This stage
// only reserves enough screen-space geometry around the current segment.
// Kept in sync with line.frag.
const float aaPixels = 1.5;

void main(void) {
    if (CurrColor.a <= 0.0 && NextColor.a <= 0.0) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }

    vec2 viewportOrigin = screen.viewport.xy;
    vec2 ndcToPixel = 0.5 * screen.viewport.zw;

    vec4 curr = screen.mvp * CurrVertex;
    vec4 next = screen.mvp * NextVertex;

    currPixel = viewportOrigin + (curr.xy / curr.w + 1.0) * ndcToPixel;
    vec2 nextPixel = viewportOrigin + (next.xy / next.w + 1.0) * ndcToPixel;

    vec2 segmentDelta = nextPixel - currPixel;
    segmentLength = length(segmentDelta);
    if (!(segmentLength > 0.0)) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
        return;
    }

    segmentTangent = segmentDelta / segmentLength;
    vec2 segmentNormal = vec2(-segmentTangent.y, segmentTangent.x);

    int flags = FollowColor.a > 0.0 ? FLAG_HAS_FOLLOW : 0;
    prevTangent = segmentTangent;
    if (PrevColor.a > 0.0) {
        flags |= FLAG_HAS_PREV;
        vec4 prev = screen.mvp * PrevVertex;
        vec2 prevPixel = viewportOrigin + (prev.xy / prev.w + 1.0) * ndcToPixel;
        vec2 prevDelta = currPixel - prevPixel;
        float prevLength = length(prevDelta);
        if (prevLength > 0.0) {
            prevTangent = prevDelta / prevLength;
            if (dot(prevTangent, segmentTangent) > 0.5)
                flags |= FLAG_SHALLOW_JOIN;
        } else {
            flags |= FLAG_SHALLOW_JOIN;
        }
    }
    joinFlags = flags;

    int idx = (gl_VertexID >> 1) & 0x1;
    vec4 pos = idx == 0 ? curr : next;
    vec4 color = idx == 0 ? CurrColor : NextColor;
    float side = dir[gl_VertexID & 0x1];
    float radius = screen.halfWidthPixels + aaPixels;
    float endpointOverlap = idx == 0 ? -radius : radius;

    vec2 offsetNdc = (side * segmentNormal * radius + segmentTangent * endpointOverlap) * screen.pixelToNdc;
    gl_Position = vec4(pos.xy + offsetNdc * pos.w, pos.zw);
    fragColor = color;
}
