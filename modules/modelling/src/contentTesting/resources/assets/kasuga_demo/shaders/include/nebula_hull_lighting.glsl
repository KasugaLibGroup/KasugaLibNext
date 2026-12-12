// Use the squared direction cosines and lobe order of Kasuga's DiffuseIrradiance.
// The six values are measured in linear space by nebula_irradiance every frame.
vec3 skyIrradiance(vec3 n) {
    vec3 w = n * n;
    return texelFetch(IrradianceSampler, ivec2(n.x < 0.0 ? 1 : 0, 0), 0).rgb * w.x
         + texelFetch(IrradianceSampler, ivec2(n.y < 0.0 ? 3 : 2, 0), 0).rgb * w.y
         + texelFetch(IrradianceSampler, ivec2(n.z < 0.0 ? 5 : 4, 0), 0).rgb * w.z;
}

float shadowVisibility(vec3 p, vec3 n, float nl) {
    vec2 pixel = 1.0 / vec2(textureSize(ReflectorDepth, 0));
    // One texel in light space in render units, for both close and port-wide views.
    float texel = 2.0 * length(LightInverse[0].xyz) * pixel.x;
    float offset = mix(.0016 * WarpStretch, texel * (.34 + .58*(1.0-nl)), CinematicHull);
    vec3 samplePoint = p + n * offset;
    vec3 uvz = (LightVP * vec4(samplePoint, 1.0)).xyz * .5 + .5;
    if (any(greaterThan(abs(uvz.xy - .5), vec2(.498))) || uvz.z <= 0.0 || uvz.z >= 1.0) return 1.0;
    float bias = (.00012 + .00042 * (1.0 - nl)) * WarpStretch;
    float depthSpan = 2.0 * length(LightInverse[2].xyz);
    vec2 receiverSlope = vec2(0);
    if (CinematicHull > .0) {
        // Compare each tap on the receiver plane. The slope is fixed in
        // light space, so it remains stable when a silhouette moves past.
        vec2 tilt = vec2(dot(LightInverse[0].xyz,n),dot(LightInverse[1].xyz,n));
        receiverSlope = tilt * (2.0*pixel) / (depthSpan * max(.19,nl));
        bias = texel * (.19 + .40*(1.0-nl)) / depthSpan;
    }
    float visible = 0.0;
    // Bilinearly weighted PCF with an extra texel on each side of the receiver.
    vec2 q = uvz.xy / pixel - .5;
    vec2 center = floor(q);
    for (int j = -1; j <= 2; ++j) {
        for (int i = -1; i <= 2; ++i) {
            vec2 tap = center + vec2(i,j);
            vec2 weight = max(vec2(0.0), 2.0 - abs(q - tap));
            float depth = texelFetch(ReflectorDepth, ivec2(tap), 0).r;
            float receiver = uvz.z + dot(tap-q, receiverSlope);
            visible += weight.x * weight.y * step(receiver - bias, depth);
        }
    }
    float edge = max(abs(uvz.x-.5), abs(uvz.y-.5));
    return mix(visible * .0625, 1.0, CinematicHull * smoothstep(.46,.498,edge));
}

// Reflective shadow map. Gather the first diffuse reflection of core light
// from illuminated surface patches. Orthographic projection makes the projected
// texel area constant and already accounts for the source's incident cosine.
vec3 hullBounce(vec3 p, vec3 n) {
    vec2 center = (LightVP * vec4(p, 1.0)).xy * .5 + .5;
    vec3 result = vec3(0.0);
    vec2 extent = vec2(textureSize(ReflectorDepth, 0));
    float span = 2.0 * length(LightInverse[0].xyz);
    vec2 spiral = vec2(1,0);
    int taps = CinematicHull > .0 ? 48 : 24;
    for (int i = 0; i < taps; ++i) {
        float t = (float(i) + .5) / float(taps);
        float radius = .15 * t * t;
        spiral = mat2(-.737369, .675490, -.675490, -.737369) * spiral;
        vec2 uv = center + spiral * (radius / span);
        if (any(greaterThan(abs(uv - .5), vec2(.5)))) continue;
        uv = (floor(uv * extent) + .5) / extent;
        float z = textureLod(ReflectorDepth, uv, 0.0).x;
        if (z >= .999999) continue;
        vec3 source = (LightInverse * vec4(vec3(uv, z) * 2.0 - 1.0, 1.0)).xyz;
        vec3 delta = source - p;
        float distance2 = dot(delta, delta);
        vec3 dir = delta * inversesqrt(distance2 + .000001);
        vec3 other = textureLod(ReflectorNormal, uv, 0.0).xyz;
        float geometry = max(dot(n, dir) - .035, 0.0) * max(-dot(other, dir), 0.0);
        float areaOverPi = 4.0 * .15 * t * radius / float(taps);
        vec4 albedo = textureLod(ReflectorPaint, uv, 0.0);
        result += albedo.rgb * (1.0 + albedo.a) * geometry * areaOverPi / (distance2 + .00012);
    }
    return min(result, vec3(.36));
}

// Near-field occlusion of the diffuse probe. Derive every distance in world
// space so a contact does not grow darker just because the camera moves closer.
float contactVisibility(vec2 sampleUV, vec3 p, vec3 normal, out vec3 localEmission) {
    localEmission = vec3(0);
    vec2 size = vec2(textureSize(CraftDepthSampler, 0));
    vec2 ray = vec2(.7071);
    float sum = 0.0;
    int taps = CinematicHull > .0 ? 32 : 16;
    for (int i = 0; i < taps; ++i) {
        ray = mat2(-.737369, .675490, -.675490, -.737369) * ray;
        float ring = 15.0 * float(i) / float(taps - 1);
        vec2 uv = sampleUV + ray * (1.5 + ring*ring * .22) / size * (size.y / 1080.0);
        if (any(greaterThan(abs(uv - .5), vec2(.5)))) continue;
        uv = (floor(uv * size) + .5) / size;
        float z = textureLod(CraftDepthSampler, uv, 0.0).r;
        if (z >= .999999) continue;
        vec4 v = InverseProjection * vec4(vec3(uv, z) * 2.0 - 1.0, 1.0);
        vec3 d = (InverseView * vec4(v.xyz / v.w, 1.0)).xyz - p;
        float d2 = dot(d, d);
        float cosine = dot(normal, d) * inversesqrt(d2 + .00000002);
        sum += max(cosine - .12, 0.0) / (1.0 + d2 * 1150.0);
        // Use the same neighbourhood to transport light from recessed cabin
        // glass, runway strips and other emitters hidden from the stellar map.
        if (CinematicHull > .0 && cosine > .04 && d2 < .0004) {
            vec4 source = textureLod(CraftSurfaceSampler, uv, 0.0);
            if (source.a > .001) {
                vec3 other = textureLod(CraftNormalSampler, uv, 0.0).xyz;
                float facing = max(0.0, -dot(other,d)) * inversesqrt(d2 + .00000002);
                float attenuation = (1.0 - smoothstep(.0001,.0004,d2)) / (1.0 + 22000.0*d2);
                localEmission += source.rgb * min(2.0,source.a) * facing * cosine * attenuation;
            }
        }
    }
    localEmission *= 4.0 / float(taps);
    return clamp(1.0 - sum * (2.88 / float(taps)), .12, 1.0);
}

float spill(vec3 delta, vec3 n, float radius) {
    return max(dot(n, normalize(delta)), 0.0) * radius * radius / (radius * radius + dot(delta, delta));
}

const float BAY_Z = -.182;

// Rectangular overhead emitters on the four hangar trusses. Sample the
// shuttle's moving pressure hull between receiver and emitter, including at rest.
vec3 bayLight(vec3 p, vec3 n, vec3 eye, float roughness, out vec3 reflection) {
    vec3 sum = vec3(0);
    reflection = vec3(0);
    vec3 toBoat = ShuttlePose.xyz - p;
    vec3 inverseSize = vec3(1.0/.00275, 1.0/.00212, 1.0/.0067);
    vec3 scaledBoat = toBoat * inverseSize;
    for (int k = 0; k < 4; k++) {
        float z = BAY_Z + .01222 + float(k) * .01598;
        for (int j = 0; j < 4; j++) {
            vec3 d = vec3((float(j)-1.5) * .00924, -.0356, z) - p;
            vec3 ray = d * inverseSize;
            float along = dot(scaledBoat, ray) / max(dot(ray,ray), .0001);
            float miss = length(scaledBoat - along * ray);
            float visible = along > .005 && along < 1.0 ? smoothstep(.78, 1.26, miss) : 1.0;
            vec3 l = normalize(d);
            float flux = max(-l.y, 0.0) * visible * .000054 / (.000051 + dot(d,d));
            float cosine = max(dot(n,l), 0.0);
            vec3 panel = mix(vec3(1.0,.66,.34), vec3(.68,.83,1.0), float(k % 2));
            sum += panel * flux * cosine;
            float gloss = mix(190.0, 18.0, roughness);
            reflection += panel * flux * cosine * pow(max(dot(n, normalize(l + eye)), 0.0), gloss) * gloss * .009;
        }
    }
    vec3 sill = vec3(sign(p.x)*.02772, -.07068, clamp(p.z, BAY_Z-.006, BAY_Z+.066));
    sum += vec3(1.0,.37,.055) * spill(sill - p, n, .006);
    vec3 wall = vec3(sign(p.x) * .0334, -.0543, clamp(p.z, BAY_Z+.012, BAY_Z+.067));
    sum += vec3(1.0, .73, .42) * spill(wall-p, n, .011) * .58;
    return sum;
}

// March from polished deck plates into the shared camera depth. Reject
// disocclusions, then refine the first crossing and fetch the reflected lamp.
// Missing rays receive the analytic bay lighting already evaluated below.
vec3 deckReflection(vec3 p, vec3 ray, float roughness) {
    vec4 from = CameraVP * vec4(p + CraftUp * .00009, 1.0);
    vec4 direction = CameraVP * vec4(ray, 0.0);
    float lo = .0, hi = .0;
    vec2 uv = vec2(0);
    for (int i = 0; i < 30; ++i) {
        float t = hi > 0.0 ? .5*(lo+hi) : .0010 + float(i)*.00225;
        vec4 clip = from + t * direction;
        if (clip.w <= .0) return vec3(0);
        vec3 screen = clip.xyz / clip.w * .5 + .5;
        if (any(greaterThan(abs(screen.xy-.5), vec2(.498)))) return vec3(0);
        float depth = textureLod(CraftDepthSampler, screen.xy, 0.0).r;
        if (screen.z <= depth) {
            lo = t;
            continue;
        }
        hi = t;
        uv = screen.xy;
        if (hi-lo > .00015) continue;
        vec4 viewHit = InverseProjection * vec4(vec3(uv, depth) * 2.0 - 1.0, 1.0);
        if (abs(1.0 / viewHit.w - clip.w) > .002) return vec3(0);
        vec4 lamp = textureLod(CraftSurfaceSampler, uv, 0.0);
        vec3 normal = textureLod(CraftNormalSampler, uv, 0.0).xyz;
        float fade = 1.0 - smoothstep(.013, .058, t);
        return lamp.rgb * lamp.a * max(0.0, -dot(ray, normal)) * fade * (1.0 - roughness);
    }
    return vec3(0);
}

vec3 craftSurface(vec2 sampleUV, vec3 p, vec4 surface, vec4 normalData, vec4 pbr) {
    vec3 paint = max(surface.rgb, vec3(0));
    vec3 n = normalize(normalData.xyz);
    vec3 v = normalize(Eye - p);
    vec3 core = CorePosition - p;
    vec3 l = CinematicHull > .0 ? StellarDirection : normalize(CorePosition - CraftPosition);
    float nl = max(dot(n, l), 0.0);
    float nv = clamp(dot(n, v), .001, 1.0);
    float metallic = clamp(pbr.x, 0.0, 1.0);
    float roughness = clamp(pbr.y, .23, .96);
    vec3 f0 = mix(vec3(.04), paint, metallic);
    vec3 diffuse = paint * (1.0 - metallic) * (1.0 - f0);
    vec3 h = normalize(l + v);
    float nh = max(dot(n,h), 0.0);
    float a2 = pow(roughness, 4.0);
    float den = nh * nh * (a2 - 1.0) + 1.0;
    float k = (roughness + 1.0) * (roughness + 1.0) * .125;
    float visibility = 1.0 / (4.0 * mix(nv, 1.0, k) * mix(nl, 1.0, k));
    vec3 fresnel = f0 + (1.0 - f0) * pow(1.0 - max(dot(v,h), 0.0), 5.0);
    vec3 specular = fresnel * a2 * visibility / max(den * den, .00001);

    vec3 key = vec3(1.05, .96, .86) * CoreStrength * 3.65;
    if (CinematicHull == 0.0) {
        float twist = .13 * sin(Time * .045);
        vec3 flow = vec3(Time * .016, -Time * .023, Time * .009) + CraftForward * WarpDistance;
        float extinction = shadowDensity(p + l * .62, twist, flow) * .68
                         + max(coarseDensity(p + l * 3.4, twist, flow), 0.0) * 1.5;
        key = vec3(.58,.78,1.12) * CoreStrength * exp(-extinction * .9) * 140.0 / (18.0 + dot(core, core));
    }
    float shadow = nl > .0 ? shadowVisibility(p, n, nl) : 0.0;
    vec3 color = (diffuse + specular) * key * nl * shadow;

    mat3 basis = mat3(CraftInverse);
    vec3 local = basis * (p - CraftPosition) / ShipScale;
    local.z /= WarpStretch;
    vec3 localN = basis * n;
    vec3 localEmission;
    float ao = pbr.z * contactVisibility(sampleUV, p, n, localEmission);
    float objectKind = normalData.w;
    float bay = 1.0 - smoothstep(.035, .042, abs(local.x));
    bay *= 1.0 - smoothstep(.018, .022, abs(local.y + .0543));
    float deckZ = local.z - BAY_Z;
    bay *= smoothstep(-.018, .006, deckZ) * (1.0 - smoothstep(.062, .070, deckZ));
    bay *= objectKind < .5 ? ShuttlePose.w : 0.0;

    vec3 reflected = reflect(-v, n);
    vec3 indirect = vec3(0);
    if (IndirectStrength > .001) {
        vec3 sky = skyIrradiance(n) * CoreStrength;
        vec3 env = skyIrradiance(reflected) * CoreStrength;
        vec3 grazing = mix(f0, max(vec3(1.0-roughness), f0), pow(1.0-nv,5.0));
        indirect = (diffuse * sky + grazing * env * (1.0-roughness*.6)) * (1.0-bay);
        indirect += diffuse * key * hullBounce(p, n);
        indirect += (diffuse + grazing * .22) * localEmission;
        indirect *= ao * IndirectStrength * mix(6.8, 2.30, CinematicHull);
    }
    if (CinematicHull > .0) {
        vec3 yard = basis * (p - BerthOrigin) / ShipScale;
        if (abs(yard.z) < .76 && abs(yard.x) < .52) {
            vec4 ribs = vec4(-.425, -.081, .243, .453);
            for (int j = 0; j < 4; ++j) {
                vec3 pad = vec3(clamp(round(yard.x/.118),-2.0,2.0)*.118,-.218,ribs[j]);
                vec3 arm = vec3(.07,.297,ribs[j]);
                float cool = spill(pad - yard, localN, .084) * smoothstep(-.218,-.14,yard.y);
                float warm = spill(arm - yard, localN, .122) * (1.0-smoothstep(.21,.30,yard.y));
                color += diffuse * ao * (cool*vec3(.34,.65,1.0) + warm*vec3(1,.77,.51)) * 2.6;
            }
        }
        // Deck floodlights illuminate the hull from their physical sockets.
        // Pressure door and overhead landing lamps belong to the fixed launch terminal.
        if (objectKind > 1.5 && abs(yard.z + 1.295) < .12 && yard.x > .40 && yard.x < .92) {
            float lampX = clamp(round((yard.x - .452) / .049), 0.0, 6.0) * .049 + .452;
            vec3 lamp = vec3(lampX,.116,-1.295 + sign(yard.z + 1.295) * .036);
            color += diffuse * vec3(1.0,.81,.55) * spill(lamp - yard, localN, .030) * 2.65;
            indirect += diffuse * vec3(.27,.14,.073) * ao * IndirectStrength * .25;
        }
        if (objectKind < .5 && local.z > .07 && local.y < .046) {
            // Approximate the luminous rims by their nearest arcs in ship space.
            vec2 radial = local.xy - vec2(0,-.0735);
            vec2 dish = radial * (.022 / max(length(radial), .001));
            vec3 toDish = vec3(dish - radial, .2385 - local.z);
            vec2 offset = local.xz - vec2(0,.304);
            vec2 lower = offset * (.036 / max(length(offset), .001));
            vec3 toSensor = vec3(lower.x-offset.x, -.001-local.y, lower.y-offset.y);
            float facing = 1.0 - smoothstep(-.008,.014,local.y);
            float falloff = smoothstep(.07,.16,local.z) * (1.0 - smoothstep(.018,.046,local.y));
            float lamps = spill(toDish,localN,.055)*1.15 + spill(toSensor,localN,.052)*facing*1.38;
            indirect += (diffuse + f0*.17) * vec3(.28,.52,1.0) * IndirectStrength * ao * lamps * falloff;
        }
        if (objectKind < .5 && local.y > .047 && local.z > .355) {
            for (int i = -1; i <= 1; i += 2) {
                vec3 lamp = vec3(.07063 * float(i), .07917, .42695);
                vec3 delta = lamp-local;
                float cone = max(dot(normalize(-delta), normalize(vec3(-.16*float(i),-.18,1))), 0.0);
                color += diffuse * vec3(1,.90,.74) * spill(delta,localN,.043) * pow(cone, 6.0) * 6.0 * ao;
            }
        }
        if (bay > .001) {
            vec3 reflectedLamps;
            vec3 panels = bayLight(local, localN, basis * v, roughness, reflectedLamps);
            color += (diffuse * panels * 5.1 + reflectedLamps * .56) * bay;
            if (local.y < -.0704 && localN.y > .88 && IndirectStrength > .001) {
                vec3 sheen = deckReflection(p, reflected, roughness);
                indirect += sheen * mix(.11, .53, pow(1.0 - nv, 4.0)) * IndirectStrength * bay;
            }
            // First diffuse return from the warm deck and lit sidewalls.
            indirect += diffuse * bay * ao * vec3(.17,.119,.068) * IndirectStrength;
        }
        if (objectKind < .5) {
            if (ShuttlePower > .001) {
                for (int j = -1; j <= 1; j += 2) {
                    vec3 exhaust = ShuttlePose.xyz + vec3(float(j)*.00405, -.001152, -.00768);
                    vec3 delta = exhaust - local;
                    float beam = smoothstep(-.008, .005, delta.z) * (1.0 - smoothstep(.01,.036,delta.z));
                    float glint = pow(max(dot(normalize(delta), basis * reflected), 0.0), 29.0);
                    color += (diffuse * 2.1 + .47 * glint) * vec3(.095,.57,1.0)
                           * spill(delta, localN, .0053) * ShuttlePower * beam;
                }
            }
            vec3 impulse = vec3(sign(local.x) * ImpulsePort.x, ImpulsePort.y, ImpulsePort.z - .016);
            vec3 driveSpill = vec3(1.0,.25,.041) * spill(impulse - local, localN, .046) * ImpulsePower * 2.4;
            float coilZ = clamp(local.z, Nozzle.z, .035);
            float coilY = mix(Nozzle.y, .098, (coilZ - Nozzle.z) / (.035 - Nozzle.z));
            vec3 coil = vec3(sign(local.x) * Nozzle.x, coilY, coilZ);
            vec3 warpSpill = vec3(.068,.36,1.0) * spill(coil - local, localN,.108) * WarpCharge * 2.72;
            float phase = local.z * 15.0 + WarpTunnelPhase * .8;
            float streak = pow(.5 + .5 * cos(phase + 2.2 * localN.x), 5.0);
            color += vec3(.13,.42,.93) * (diffuse + .18 * pow(1.0 - nv, 2.0))
                   * (.10 + .74 * streak) * WarpActive * (.35 + abs(localN.x));
            float wave = exp(-pow(abs(local.z + (JumpAge - .06) * 3.5) * 4.3, 2.0));
            color += (diffuse * max(dot(localN, normalize(vec3(-.5,.62,.32))), 0.0)
                      + .055 * pow(1.0 - nv, 3.5)) * vec3(.32,.61,1.0) * wave * WarpFlash * 2.1;
            indirect += (diffuse + .3 * f0 * pow(1.0 - nv, 3.0)) * (driveSpill + warpSpill) * ao * IndirectStrength;
        }
    }
    if (CraftDebug == 3) return indirect;
    color += indirect + paint * max(pbr.w, 0.0);
    for (int i = 0; i < LightCount && i < 2; i++) {
        vec4 strike = texelFetch(DataSampler, 24+i);
        color += diffuse * vec3(.35,.55,1.0) * strike.w * 2.2 * spill(strike.xyz-p,n,1.0);
    }
    return color + diffuse * vec3(.6,.78,1.0) * GlobalFlash * .42;
}
