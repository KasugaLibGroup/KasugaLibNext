// 16 KB L1-pinned hardware-bilinear 3D value noise using paired (z, z+1) RG channels.
float noise(vec3 p) {
    vec3 i = mod(floor(p), 64.0);
    vec3 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    vec2 uv = (i.xy + vec2(37.0, 17.0) * i.z + f.xy + .5) * (1.0 / 64.0);
    vec2 rg = textureLod(NoiseSampler, uv, 0.0).rg;
    return mix(rg.x, rg.y, f.z);
}

// Fast 2-tap coarse occlusion field for blurred shadow marches.
float coarseDensity(vec3 p, float timeTwist, vec3 flow) {
    vec3 q = p * vec3(1.0 / 21.0, 1.0 / 12.0, 1.0 / 15.0);
    float qLen2 = dot(q, q);
    if (qLen2 >= 1.20) return 0.0;
    float envelope = qLen2 < .12 ? 1.0 : 1.0 - smoothstep(.35, 1.05, sqrt(qLen2));

    float pY = p.y;
    float corridorBand = (1.0 - smoothstep(.30, 1.05, pY)) * smoothstep(-2.4, -.95, pY);
    float a = .035 * pY + timeTwist;
    float a2 = a * a;
    float sa = a * (1.0 - a2 * .166667), ca = 1.0 - a2 * (.5 - a2 * .041667);
    vec2 twXZ = mat2(ca, -sa, sa, ca) * p.xz;

    vec2 canyon = vec2(twXZ.x, pY) - vec2(2.0 + sin(twXZ.y * .18) * .8, 2.0 + cos(twXZ.y * .12) * .8);
    float radius = length(canyon * vec2(.9, 1.2));

    float warpMorph = clamp(WarpActive + (WarpStretch - 1.0) * 0.55, 0.0, 1.3);
    if (warpMorph > 0.001) {
        float latDist = length(p - CraftPosition - CraftForward * dot(p - CraftPosition, CraftForward));
        radius += (1.0 - smoothstep(.6, 2.6, latDist)) * (0.85 * warpMorph);
    }

    if (radius < 2.25 && corridorBand <= .001) return 0.0;
    float rift = smoothstep(2.70, 4.50, radius);
    if (rift <= .001 && corridorBand <= .001) return 0.0;

    if (warpMorph > 0.001) {
        float axialScale = mix(1.0, 0.15, clamp(warpMorph, 0.0, 1.0));
        vec3 toP = p - CraftPosition;
        float along = dot(toP, CraftForward);
        vec3 warpShift = CraftForward * (WarpDistance * 0.65);
        p = CraftPosition + (toP - CraftForward * along) + CraftForward * (along * axialScale) + warpShift;
    }

    float broad = .14 + .72 * noise(p * .145 + flow);
    float detail = .15 + .70 * noise(p * .46 + flow * .46 + broad * 3.5);
    float folds = max(0.0, broad * .6 + detail * .5 + .06 - .60) * 8.6;
    float corridorMist = corridorBand > .001 ? (1.1 + 1.8 * smoothstep(.28, .74, broad * .55 + detail * .45)) * .70 * corridorBand * (1.0 - rift) : 0.0;
    return (folds * (.003 + .997 * rift) + corridorMist) * envelope;
}

// Distant dust beyond the local marching volume. Sample the very same unwrapped
// sky at infinity from the camera, the diffuse probe and glossy surfaces.
vec3 distantDust(vec3 ray) {
    vec3 p = ray * vec3(6.5, 10.5, 6.5);
    vec3 drift = vec3(noise(p*.52), noise(p*.48 + 11.5), noise(p*.55 - 6.1)) - .5;
    float latitude = dot(ray, normalize(vec3(.24, 1.0, .11))) + drift.x * .49;
    float belt = exp(-13.0 * latitude * latitude);
    if (belt < .003) return vec3(0.0);
    p += 2.85 * drift + .42 * noise(p + 7.2);
    float cloud = noise(p) * .52 + noise(p * 2.16) * .26 + noise(p * 4.21) * .13
                + noise(p * 8.53) * .06 + noise(p * 17.16) * .03;
    float edge = smoothstep(.33, .69, cloud);
    float gas = edge * (.22 + .78 * edge);
    float dust = smoothstep(.42, .64, noise(p * 1.71 + cloud * 2.4));
    vec3 tint = mix(vec3(.018,.071,.127), vec3(.15,.058,.026),
                    smoothstep(.22, .78, noise(p * .33 + 2.5)));
    vec3 ridge = vec3(.15, .24, .31) * pow(max(0.0, 1.0 - abs(cloud-.65)*4.5), 4.0);
    return belt * (tint * gas + ridge * .38) * (1.0 - .86 * dust);
}
