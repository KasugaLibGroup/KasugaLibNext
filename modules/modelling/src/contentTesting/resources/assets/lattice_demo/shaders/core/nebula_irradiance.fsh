#version 150
uniform sampler2D NoiseSampler;
uniform float Time;
uniform float CinematicHull;
uniform vec3 CorePosition;
uniform vec3 StellarDirection;
uniform vec3 CraftPosition;
uniform vec3 CraftForward;
uniform float WarpActive;
uniform float WarpStretch;
uniform float WarpDistance;
out vec4 fragColor;

#moj_import <lattice_demo:nebula_density.glsl>

// DiffuseIrradiance lobe order (+X, -X, +Y, -Y, +Z, -Z). The probe moves with
// the ship, but stays world aligned. Integrate scattered radiance before tone mapping.
void main() {
    int index = int(gl_FragCoord.x);
    vec3 normal = vec3(0);
    normal[index / 2] = (index % 2 == 0) ? 1.0 : -1.0;
    vec3 sum = vec3(0);
    float weight = 0.0;
    float twist = .13 * sin(Time * .045);
    vec3 flow = vec3(.016, -.023, .009) * Time + CraftForward * WarpDistance;
    for (int ray = 0; ray < 96; ++ray) {
        float h = (float(ray) + .5) / 48.0 - 1.0;
        float angle = float(ray) * 2.39996323;
        float r = sqrt(1.0 - h*h);
        vec3 rd = vec3(r * cos(angle), h, r * sin(angle));
        float cosine = dot(rd, normal);
        if (cosine <= 0.0) continue;
        float transmission = 1.0;
        vec3 scattered = vec3(0);
        for (int i = 0; i < 16; ++i) {
            vec3 q = CraftPosition + rd * ((float(i) + .5) * 1.125);
            float density = max(coarseDensity(q, twist, flow), 0.0);
            if (density < .0001) continue;
            vec3 delta = CinematicHull > .0 ? StellarDirection * 9.0 : CorePosition - q;
            vec3 incoming = normalize(delta);
            float shadow = max(coarseDensity(q + incoming * .62, twist, flow), 0.0)
                         + max(coarseDensity(q + incoming * 3.4, twist, flow), 0.0) * 3.0;
            float forward = max(dot(incoming, rd), 0.0);
            float phase = .24 + 1.05 * pow(forward, 4.5);
            float tint = smoothstep(-12.0, 14.0, q.x + q.z * .45);
            vec3 source = mix(vec3(.65,.31,.15), vec3(.27,.66,1.35), tint);
            vec3 radiance = vec3(.048,.072,.112) + source * phase * exp(-shadow) * 78.0 / (8.0 + dot(delta,delta));
            float opacity = 1.0 - exp(-density * .1125);
            scattered += transmission * opacity * radiance;
            transmission *= 1.0 - opacity;
        }
        if (CinematicHull > .0) scattered += vec3(.011,.015,.024)
                + transmission * distantDust(rd) * 1.5 * (1.0 - WarpActive);
        sum += cosine * scattered;
        weight += cosine;
    }
    fragColor = vec4(sum / weight, 1.0);
}
