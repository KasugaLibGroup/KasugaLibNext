#version 150

uniform float FlowTime;

in vec2 localPosition;
in vec2 edgePosition;
in vec4 tint;
flat in ivec2 borders;
out vec4 fragColor;

float hash(vec2 point) {
    vec3 p = fract(vec3(point.xyx) * vec3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}

float noise(vec2 point) {
    vec2 cell = floor(point);
    vec2 f = fract(point);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(cell), hash(cell + vec2(1.0, 0.0)), f.x),
               mix(hash(cell + vec2(0.0, 1.0)), hash(cell + 1.0), f.x), f.y);
}

float edgeFade(float position, int border) {
    float start = (border & 1) != 0 ? smoothstep(-1.0, 0.13, position) : 1.0;
    float end = (border & 2) != 0 ? 1.0 - smoothstep(0.87, 2.0, position) : 1.0;
    return start * end;
}

void main() {
    vec2 drift = vec2(-0.037, 0.007) * FlowTime;
    vec2 p = localPosition * vec2(0.90, 1.45) + drift;
    float wisps = noise(p) * 0.68 + noise(p * 2.4 + 2.7) * 0.32;
    float density = mix(0.42, 1.10, smoothstep(0.08, 0.94, wisps));
    float alpha = tint.a * density * edgeFade(edgePosition.x, borders.x) * edgeFade(edgePosition.y, borders.y);
    fragColor = vec4(tint.rgb, alpha);
}
