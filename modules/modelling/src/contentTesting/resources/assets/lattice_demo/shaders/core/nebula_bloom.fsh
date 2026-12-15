#version 150
in vec2 texCoord;
uniform sampler2D Scene;
uniform float Extract;
out vec4 fragColor;

void main() {
    // Each bilinear sample integrates a 2x2 block. Overlap neighbouring footprints
    // so a sub-pixel lamp does not blink as it crosses a downsample boundary.
    vec2 pixel = 1.0 / vec2(textureSize(Scene, 0));
    vec3 sum = vec3(0.0);
    for (int y = -3; y <= 3; y += 2) {
        for (int x = -3; x <= 3; x += 2) {
            vec2 tap = vec2(x, y);
            vec2 uv = clamp(texCoord + tap * pixel, .5 * pixel, 1.0 - .5 * pixel);
            vec3 value = texture(Scene, uv).rgb;
            float peak = max(value.r, max(value.g, value.b));
            float threshold = smoothstep(.15, .93, peak);
            vec2 weight = 4.0 - abs(tap);
            sum += value * mix(1.0, threshold, Extract) * weight.x * weight.y;
        }
    }
    fragColor = vec4(sum / 64.0, 1.0);
}
