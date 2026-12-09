#version 150
uniform sampler2D Sampler0;
uniform vec2 ViewportSize;
uniform float HasView;
uniform float Time;
in vec2 aperture;
in vec3 edgeColor;
out vec4 fragColor;

void main() {
    float radius = length(aperture);
    if (radius > 1.0) discard;
    vec3 view = edgeColor * (0.075 + 0.08 * radius);
    if (HasView > 0.5) view = texture(Sampler0, gl_FragCoord.xy / ViewportSize).rgb;
    float angle = atan(aperture.y, aperture.x);
    float pulse = 0.75 + 0.25 * sin(6.0 * angle + 2.1 * Time);
    float rim = smoothstep(0.83, 0.96, radius);
    float core = exp(-pow((radius - 0.943) * 31.0, 2.0));
    fragColor = vec4(mix(view, edgeColor * pulse, rim) + vec3(core * 0.58), 1.0);
}
