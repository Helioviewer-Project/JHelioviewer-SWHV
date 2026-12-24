#version 300 es

precision highp float;

in vec2 texCoord;
out vec4 outColor;

uniform vec4 color;
uniform sampler2D image;

void main(void) {
    vec4 texel = texture(image, texCoord);
    if (texel.a == 0.0)
        discard;
    outColor = color * texel;
}
