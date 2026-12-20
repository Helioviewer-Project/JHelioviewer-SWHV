#version 300 es

layout(location = 0) in vec4 Vertex;

layout(std140) uniform ScreenBlock {
    mat4 inverseMVP;
    vec4 mapBounds; // xStart, xStop, yStart, yStop
    vec2 latiOrigin;
    float iaspect;
    float padding0;
    vec4 warp; // limbPosition, invOneMinusLimb, warpScale, invLambda; (1, 0, 0, 0) when linear
} screen;

// Convert normalized screen coordinates to the view-aligned plane in scene units.
// The projection is orthographic, so xy is affine in Vertex.xy and needs no perspective divide.
out vec2 viewPosition;

void main(void) {
    gl_Position = Vertex;
    viewPosition = (screen.inverseMVP * vec4(Vertex.xy, -1., 1.)).xy;
}
