#version 300 es
precision highp float;
precision highp int;

in vec2 uv;
in vec2 pixel;
flat in vec4 geometry;
flat in vec4 params;
flat in vec4 color;
flat in int kind;
uniform highp sampler2D source;
uniform highp sampler2D lookup;
out vec4 result;

void main() {
    result = color;
    vec2 a = geometry.xy;
    vec2 b = geometry.zw;
    if (kind == 1) {
        vec2 p = floor(params.x == 0.0 ? pixel : pixel.yx);
        float offset = (p.x - a.x) * (b.y - a.y) / max(1.0, b.x - a.x);
        if (p.y != a.y + floor(offset + 0.5)) discard;
    } else if (kind == 2 || kind == 3) {
        vec2 delta = b - a;
        float t = clamp(dot(pixel - a, delta) / max(0.001, dot(delta, delta)), 0.0, 1.0);
        float d = kind == 2 ? distance(pixel, a + delta * t)
                            : abs(distance(pixel, (a + b) * 0.5) - delta.x * 0.5);
        result *= clamp(0.5 + params.x * 0.5 - d, 0.0, 1.0);
    } else if (kind == 4) {
        result = textureLod(source, uv, 0.0);
    } else if (kind == 5) {
        result = textureLod(lookup, vec2(textureLod(source, uv, 0.0).r, 0.5), 0.0);
    } else if (kind == 6) {
        ivec2 p = ivec2(pixel - a);
        int column = int(texelFetch(lookup, ivec2(p.x, 0), 0).r);
        int bin = int(texelFetch(lookup, ivec2(p.y, 1), 0).r);
        if (column < 0 || bin < 0) discard;
        float shade = texelFetch(source, ivec2(bin, column), 0).r;
        if (shade < 0.0) discard;
        result = vec4(vec3(shade), 1.0);
    } else if (kind == 7) {
        result *= textureLod(source, uv, 0.0).r;
    }
}
