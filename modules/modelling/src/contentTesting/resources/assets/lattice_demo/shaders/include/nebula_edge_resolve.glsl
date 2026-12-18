// Estimate coverage in perceptual light, but return linear HDR for the lens.
float edgeLuma(vec3 rgb) {
    float y = max(0.0, dot(rgb, vec3(.2126, .7152, .0722)));
    return sqrt(y / (1.0 + y));
}

vec3 readScene(sampler2D src, vec2 uv, vec2 pixel) {
    return textureLod(src, clamp(uv, pixel * .5, 1.0 - pixel * .5), 0.0).rgb;
}

float edgeSample(sampler2D src, vec2 uv, vec2 pixel) {
    return edgeLuma(readScene(src, uv, pixel));
}

// Walk both ways along a contour, stopping on a corner or end of a stair step.
vec2 findEnd(sampler2D src, vec2 uv, vec2 pixel, vec2 along, float level, float threshold) {
    float distancePx = 1.0;
    float delta = 0.0;
    for (int j = 0; j < 5; ++j) {
        delta = edgeSample(src, uv + distancePx * along, pixel) - level;
        if (abs(delta) >= threshold) return vec2(distancePx, delta);
        distancePx += j < 2 ? 1.0 : 2.0;
    }
    return vec2(distancePx, 0.0);
}

vec3 resolveEdges(sampler2D src, vec2 uv, float amount) {
    vec2 px = 1.0 / vec2(textureSize(src, 0));
    vec3 color = readScene(src, uv, px);
    if (amount <= 0.0) return color;
    vec2 x = vec2(px.x, 0.0);
    vec2 y = vec2(0.0, px.y);
    float c = edgeLuma(color);
    float n = edgeSample(src, uv+y, px);
    float s = edgeSample(src, uv-y, px);
    float e = edgeSample(src, uv+x, px);
    float w = edgeSample(src, uv-x, px);
    float high = max(c, max(max(n,s), max(e,w)));
    float low = min(c, min(min(n,s), min(e,w)));
    float range = high-low;
    if (range < max(.026, high * .115)) return color;

    float ne = edgeSample(src, uv+y+x, px);
    float se = edgeSample(src, uv-y+x, px);
    float nw = edgeSample(src, uv+y-x, px);
    float sw = edgeSample(src, uv-y-x, px);
    float horizontal = abs(nw+sw-2.0*w) + 2.0*abs(n+s-2.0*c) + abs(ne+se-2.0*e);
    float vertical = abs(nw+ne-2.0*n) + 2.0*abs(w+e-2.0*c) + abs(sw+se-2.0*s);
    bool alongX = horizontal >= vertical;
    vec2 along = alongX ? x : y;
    vec2 across = alongX ? y : x;
    float plus = alongX ? n : e;
    float minus = alongX ? s : w;
    bool positive = abs(plus-c) >= abs(minus-c);
    float neighbor = positive ? plus : minus;
    if (!positive) across = -across;
    float gradient = abs(neighbor-c);
    if (gradient < .02) return color;
    float level = (neighbor+c)*.5;
    vec2 start = uv + .5*across;
    vec2 left = findEnd(src, start, px, -along, level, gradient*.25);
    vec2 right = findEnd(src, start, px, along, level, gradient*.25);
    vec2 nearest = left.x < right.x ? left : right;
    float shift = nearest.y * (c-level) < 0.0 ? .5 - nearest.x / (left.x + right.x) : 0.0;
    float localMean = (2.0*(n+s+e+w)+ne+nw+se+sw)/12.0;
    float subpixel = smoothstep(.08, .92, abs(localMean-c)/range);
    shift = max(shift, .32*subpixel*subpixel) * amount;
    // Keep a super-white emitter from bleeding its full radiance onto a dark pixel.
    vec3 other = readScene(src, uv+across, px);
    float weight = shift * (1.0+c) / mix(1.0+neighbor, 1.0+c, shift);
    return mix(color, other, weight);
}
