// Far stars are indexed by world direction, not attached to the camera or ship.
vec3 cinematicFarStars(vec3 ray, float angularStep) {
    vec2 angle = vec2(atan(ray.x, ray.z), asin(clamp(ray.y, -.9999, .9999)));
    vec2 grid = angle * vec2(162.0, 218.0);
    vec2 cell = floor(grid);
    vec2 sub = fract(grid) - .5;
    float pick = fract(sin(dot(cell, vec2(127.1, 311.7))) * 43758.5453);
    vec2 center = (vec2(fract(pick * 37.31), fract(pick * 53.83)) - .5) * .66;
    float latitude = max(.18, length(ray.xz));
    float pixelFootprint = clamp(length(vec2(162.0 / latitude, 218.0)) * angularStep * .67, .035, .13);
    float radius = mix(.036, .095, pow(fract(pick * 89.0), 4.0));
    float star = 1.0 - smoothstep(radius, radius + pixelFootprint, length(sub - center));
    vec3 color = mix(vec3(.44, .61, 1.0), vec3(1.0, .79, .63), fract(pick * 179.0));
    return color * star * step(pick, .063) * mix(.055, .52, 1.0 - smoothstep(.0, .023, pick));
}

vec3 impulseExhaust(vec3 origin, vec3 ray, float depth) {
    if (ImpulsePower <= .001) return vec3(0.0);
    mat3 basis = mat3(CraftInverse);
    vec3 ro = basis * (origin - CraftPosition) / ShipScale;
    vec3 rd = basis * ray;
    vec3 result = vec3(0.0);
    vec3 invRay = mix(vec3(-1.0), vec3(1.0), greaterThanEqual(rd, vec3(0.0))) / max(abs(rd), vec3(1e-6));
    for (int j = -1; j <= 1; j += 2) {
        vec3 start = vec3(float(j)*ImpulsePort.x, ImpulsePort.y, ImpulsePort.z - .0004);
        // Clip the glowing gas to the nozzle's aft half-space and the first visible surface.
        vec3 p = ro - start;
        vec2 bounds = rayBox(p, invRay, vec3(-.040,-.017,-.074), vec3(.040,.017,0.0));
        float nearT = max(0.0, bounds.x);
        float farT = min(bounds.y, depth / ShipScale);
        if (farT <= nearT) continue;
        float ds = (farT - nearT) / 16.0;
        for (int k = 0; k < 16; ++k) {
            vec3 local = p + rd * (nearT + (float(k) + .5) * ds);
            float z = -local.z;
            vec2 r = local.xy / (vec2(.0165,.0054) + vec2(.069,.043)*z);
            float core = exp(-1.42 * dot(r*r, r*r));
            float falloff = exp(-z*74.0) * (1.0 - smoothstep(.044,.074,z));
            result += vec3(1.0,.31,.075) * (core * falloff * ds);
        }
    }
    return result * ImpulsePower * 39.0;
}

// Advect filaments along three shells around the flight path. The intersections
// are in ship space so the vanishing point follows the heading during the pan.
vec3 cinematicWarpStream(vec3 ro, vec3 rd, vec3 cloud, float angularStep) {
    float activation = smoothstep(-.24, .39, JumpAge);
    if (activation < .001) return cloud;
    vec3 origin = mat3(CraftInverse) * (ro - CraftPosition);
    vec3 direction = mat3(CraftInverse) * rd;
    float a = dot(direction.xy, direction.xy);
    // Near the flight axis the angular lanes project into subpixel clusters.
    activation *= smoothstep(.014, .21, a);
    if (activation < .001) return cloud;
    float b = dot(origin.xy, direction.xy);
    vec3 glow = vec3(0.0);
    for (int layer = 0; layer < 3; ++layer) {
        float radius = layer == 0 ? 4.75 : (layer == 1 ? 10.5 : 17.0);
        float c = dot(origin.xy, origin.xy) - radius * radius;
        float disc = b*b - a*c;
        if (disc <= .0) continue;
        float chord = sqrt(disc);
        float t = (-b + chord) / a;
        if (t < .0) continue;
        vec3 point = origin + direction * t;
        vec2 arc = point.xy / radius;
        float speed = layer == 0 ? 1.0 : (layer == 1 ? .67 : .41);
        float flow = (point.z + WarpDistance * speed) / radius;
        float billow = noise(vec3(arc * 3.6, flow * .47));
        float mist = noise(vec3(arc * 15.0, flow + billow));
        float wisp = noise(vec3(arc * 48.0, flow * 2.3));
        float band = smoothstep(.34, .79, .41 * billow + .37 * mist + .22 * wisp);
        vec3 hue = mix(vec3(.034,.064,.19), vec3(.095,.40,.77), smoothstep(.25,.79,mist));
        float curl = noise(vec3(arc * 98.0, flow * 3.7 + mist));
        float incidence = chord / (radius * sqrt(a));
        float shell = (layer == 2 ? .43 : .91) * smoothstep(.0, .27, incidence) * smoothstep(.0, .85, t);
        glow += hue * band * shell * (.21 + .67 * pow(wisp, 4.0) + .18 * curl);
        // Shorter, faster, narrow trails are scattered through the nearer gas.
        float lane = (atan(arc.y, arc.x) / 6.2831853 + .5) * 1232.0;
        float seed = fract(sin(floor(lane) * 13.073 + radius) * 25167.37);
        float streak = abs(fract(flow * (1.45 + seed) + seed * 117.0) - .5);
        float offset = abs(fract(lane) - .5);
        // Differentiate the cylinder intersection analytically. Neighbouring
        // fragments can miss this shell or resolve a different ray count.
        float laneWidth = angularStep * t * sqrt(a) * (1232.0 / 6.2831853) / max(.001, chord);
        float footprint = clamp(laneWidth * .52, .10, .42);
        float thread = exp(-offset * offset / (footprint * footprint)) * (.10 / footprint);
        float trail = shell * thread * (1.0 - smoothstep(.0,.29,streak));
        glow += vec3(.64,.81,1.0) * trail * smoothstep(.69, 1.0, seed);
        // Moving dust in the gaps uses the same trajectory and phase as the gas.
        float head = fract(flow * (3.1 + seed) + seed * 219.0);
        float fleck = smoothstep(.06, .088, head) * (1.0 - smoothstep(.088, .21, head));
        glow += vec3(.54,.76,1.0) * fleck * shell * thread * (1.0 - smoothstep(.0,.42,seed)) * 1.6;
    }
    return mix(cloud, cloud * .63 + glow, activation);
}

// Each filament starts on a moving engine and grows back along the distance flown.
vec3 ionWake(vec3 eye, vec3 ray, float depth) {
    if (JumpAge <= -.14) return vec3(0.0);
    float ramp = smoothstep(-.14, .36, JumpAge);
    float run = dot(CraftPosition - BerthOrigin, CraftForward) - JumpOrigin;
    float reach = max(.005, run + 1.32 * ramp);
    vec3 result = vec3(0.0);
    for (int j = -1; j <= 1; j += 2) {
        vec3 start = CraftPosition + ShipScale * (CraftRight * (float(j) * Nozzle.x)
                   + CraftUp * Nozzle.y + CraftForward * (Nozzle.z * WarpStretch));
        vec2 beam = segmentRay(eye, ray, start, start - CraftForward * reach);
        if (beam.y <= 0.0 || beam.y >= depth) continue;
        vec3 delta = eye + ray * beam.y - start;
        float z = -dot(delta, CraftForward);
        float edge = smoothstep(0.0, .06, z) * (1.0 - smoothstep(.79, 1.0, z / reach));
        float travel = clamp(z, 0.0, 21.0);
        float width = max(.017 + .004 * travel, beam.y * .00085);
        vec3 p = vec3(dot(delta,CraftRight),dot(delta,CraftUp),z);
        float swirl = noise(p * vec3(13.0, 13.0, .72) + vec3(3.1, 0, WarpDistance*.23));
        float r = beam.x / width;
        float filament = exp(-r*r*1.86) * (1.4 + .87*swirl);
        float vapour = exp(-r*r*.114) * (.16 + .64*swirl*swirl);
        float decay = exp(-.104 * max(z,0.0));
        result += edge * decay * (vec3(.43,.88,1.6)*filament + vec3(.065,.37,1.14)*vapour);
    }
    return result * ramp;
}
