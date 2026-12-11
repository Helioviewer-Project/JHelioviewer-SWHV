void main(void) {
    float viewRadius = length(viewPosition);
    float t = 2. * viewRadius;
    if (t > 1.)
        discard;
    vec2 hpcXY = t == 0. ? vec2(0.) : (unwarpRadius(t) / viewRadius) * viewPosition;
    renderHpc(vec3(hpcXY, -images[0].observerDistance), vec3(hpcXY, -images[1].observerDistance));
}
