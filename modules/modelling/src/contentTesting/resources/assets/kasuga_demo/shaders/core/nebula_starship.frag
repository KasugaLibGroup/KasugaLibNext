#version 330 core

in vec3 vLocal;
in vec3 vModelNormal;
in vec3 vWorld;
in vec3 vNormal;
in vec2 vUv;
in vec4 vColor;
flat in vec4 vMaterial;

uniform float Time;
uniform float HullTextureStrength;
uniform float WarpCharge;
uniform float WarpActive;
uniform vec3 Nozzle;
uniform float ImpulsePower;
uniform float ShuttlePower;
uniform int ObjectKind;
uniform int Cinematic;
uniform sampler2D AlloyDetail;
uniform sampler2D ServiceDetail;
uniform sampler2D PressureDetail;
uniform sampler2D EngineDetail;
uniform sampler2D BerthDetail;
uniform sampler2D RadiatorDetail;
uniform sampler2D DeckDetail;
uniform sampler2D CabinDetail;
uniform sampler2D ConduitDetail;
uniform sampler2D BlanketDetail;
uniform vec3 Viewer;
uniform vec3 CraftRight;
uniform vec3 CraftUp;
uniform vec3 CraftForward;
uniform float MetresPerUnit;
uniform float MetresPerRenderUnit;
uniform sampler2D AlbedoMap;
uniform sampler2D NormalMap;
uniform sampler2D MetallicRoughnessMap;
uniform sampler2D EmissiveMap;

layout(location = 0) out vec4 outSurface;
layout(location = 1) out vec4 outNormal;
layout(location = 2) out vec4 outPbr;

float panelLine(float value, float period, float width) {
    float cell = fract(value / period);
    float footprint = min(fwidth(value) / period, .5);
    float distanceToLine = min(cell, 1.0 - cell);
    float line = 1.0 - smoothstep(max(width * .35 - footprint, 0.0), width + footprint, distanceToLine);
    return mix(line * width / (width + footprint), 1.35 * width, smoothstep(.13, .42, footprint));
}

// Texture gradients are established before selecting a material. Both sides
// of a nacelle and its crown keep the brush direction along its long axis.
vec3 skin(sampler2D sheet, vec3 p, vec3 dx, vec3 dy, vec3 weights, float period) {
    p = p / period + vec3(.31, .43, .17);
    dx /= period;
    dy /= period;
    return textureGrad(sheet, p.zy, dx.zy, dy.zy).rgb * weights.x
         + textureGrad(sheet, p.zx, dx.zx, dy.zx).rgb * weights.y
         + textureGrad(sheet, p.xy, dx.xy, dy.xy).rgb * weights.z;
}

// Filter a physical joint across the projected pixel width, including long
// grazing footprints where a subpixel gap should retain only its mean energy.
float joint(float distanceM, float pixelM, float widthM) {
    float span = max(pixelM, .0001);
    float halfWidth = .5 * widthM;
    float hi = min(halfWidth, distanceM + .5 * span);
    float lo = max(-halfWidth, distanceM - .5 * span);
    return max(0.0, hi - lo) / span;
}

// Eight-metre concentric courses with interlocking pearl inlays. Each ring
// contains a multiple of eight sectors so the pattern closes at the meridian.
vec3 saucerPlating(vec2 p, vec2 dx, vec2 dy) {
    float r = max(length(p), .01);
    vec2 radial = p / r;
    vec2 tangent = vec2(radial.y, -radial.x);
    float dr = abs(dot(radial, dx)) + abs(dot(radial, dy));
    float ds = abs(dot(tangent, dx)) + abs(dot(tangent, dy));
    float row = r / 8.4;
    float ring = floor(row);
    float sectors = max(8.0, 8.0 * round((ring + .5) * .78539816));
    float angle = atan(p.x, p.y) / 6.28318531;
    float sector = angle * sectors + mod(ring, 2.0) * .5;
    float pitch = 6.28318531 * r / sectors;
    vec2 uv = fract(vec2(sector, row));
    vec2 edge = .5 - abs(uv - .5);
    float gap = max(joint(edge.y * 8.4, dr, .038), joint(edge.x * pitch, ds, .028));
    float flip = mod(floor(sector) + floor(.5*ring), 2.0);
    float x = mix(uv.x, 1.0 - uv.x, flip);
    float feather = clamp(max(dr, ds) / 8.4, .002, .11);
    float stepA = smoothstep(.23-feather, .23+feather, uv.y);
    float stepB = smoothstep(.53-feather, .53+feather, uv.y);
    float stepC = smoothstep(.78-feather, .78+feather, uv.y);
    float notch = .26 + .24 * stepA + .22 * stepB - .39 * stepC;
    float inlay = smoothstep(notch-feather, notch+feather, x) - .5;
    float variation = .50 * (flip-.5) + inlay * (1.0 - 2.0*flip);
    float visibility = smoothstep(17.0, 28.0, r) * (1.0 - smoothstep(1.5, 5.0, max(ds,dr)));
    // A shallow rebated shoulder catches light on the two lips of a seam.
    // Integrate it over the pixel independently of the narrower dark gap.
    float lip = max(joint(edge.y * 8.4, dr, .128), joint(edge.x * pitch, ds, .118));
    return vec3(variation, gap, lip) * visibility;
}

// Ray-box interior mapping in metres behind the actual recessed window.
// The sill never changes depth, but a lateral track reveals the return wall.
vec3 cabin(vec3 n, bool wide, vec2 pixelUV, out float lamp) {
    vec3 side = normalize(cross(CraftUp, n));
    vec3 up = cross(n, side);
    vec3 ray = normalize(vWorld - Viewer);
    vec3 dir = vec3(dot(ray, side), dot(ray, up), max(.001, -dot(ray, n)));
    vec2 span = wide ? vec2(6.14,1.45) : vec2(2.18,1.08);
    vec3 room = wide ? vec3(3.7,1.53,4.4) : vec3(1.88,1.47,3.25);
    vec3 opening = vec3((vUv-.5) * span, 0);
    vec3 dist = (room - sign(dir) * opening) / max(abs(dir), vec3(.0001));
    vec3 q = opening + dir * min(min(dist.x,dist.y),dist.z);
    bool back = dist.z <= min(dist.x,dist.y);
    bool wall = dist.x <= dist.y;
    vec2 wallUV = vec2(back ? .5 + .5*q.x/room.x : q.z/room.z, .5 + .5*q.y/room.y);
    if (wide && back) wallUV.x *= 2.0;
    float footprint = max(pixelUV.x, pixelUV.y);
    float lod = log2(max(1.0, footprint * .57 * float(textureSize(CabinDetail,0).x) / max(.22,dir.z)));
    vec3 bulkhead = textureLod(CabinDetail, wallUV, lod).rgb;
    float band = 1.0 - smoothstep(.022,.052,abs(wallUV.y-.916));
    lamp = band * (back ? 1.0 : .51);
    if (back || wall) {
        bulkhead *= back ? 1.0 : .59;
    } else {
        bool ceiling = q.y > 0.0;
        lamp = ceiling ? 1.0 - smoothstep(.05, .12, abs(fract(q.z*.72)-.5)) : 0.0;
        bulkhead = vec3(ceiling ? .26 + .63*lamp : .058);
    }
    float visibility = (1.0 - smoothstep(.075,.28,footprint)) * smoothstep(.045,.22,dir.z);
    lamp *= visibility;
    return mix(vec3(.84), vec3(.135) + 1.35*bulkhead, visibility * HullTextureStrength);
}

// Trace from the curved cover into the concentric inner winding. The
// stationary retaining spine and the counter-rotating vanes are real mesh.
vec3 collectorGlass(bool vane, out float flux) {
    float side = sign(vLocal.x);
    vec3 radii = vec3(.032,.032,.0355);
    vec3 shell = (vLocal - vec3(side*Nozzle.x,.098,0.0)) / radii;
    vec3 opticalAxis = normalize(shell / radii);
    vec3 incident = normalize(vWorld - Viewer) * mat3(CraftRight,CraftUp,CraftForward);
    vec3 inside = normalize(refract(incident, opticalAxis, 1.0 / 1.48) / radii);
    float b = dot(shell, inside);
    float travel = max(0.0, -b - sqrt(max(0.0, b*b - dot(shell,shell) + .81)));
    vec2 iris = (shell + inside * travel).xy / .90;
    float radius = max(.0001, length(iris));
    float phase = atan(iris.y, iris.x + .000001) + .44 * radius*radius
                + side * (.23 * Time + .38 * WarpCharge);
    float pixel = length(fwidth(iris));
    float aperture = 1.0 - smoothstep(.80,1.03,radius);
    float core = 1.0 - smoothstep(.19,.80,radius);
    float falloff = smoothstep(.16,.32,radius) * aperture;
    // Resolve the fine internal fins to their mean in distant shots.
    float modulation = 1.0 - smoothstep(.32,1.1, 15.28*pixel/radius);
    float fins = (.5 + .5*cos(48.0*phase)) * modulation + .5*(1.0-modulation);
    float innerRing = exp(-pow(abs(radius-.493)*24.0,2.0));
    float rim = exp(-pow(abs(radius-.885)*38.0,2.0));
    float power = smoothstep(.0,.78,WarpCharge);
    float edge = 1.0 - max(0.0,-dot(incident, opticalAxis));
    vec3 tint = mix(vec3(.006,.012,.034),vec3(.023,.061,.285),aperture);
    tint += vec3(.115,.208,.248)*core + vec3(.073,.18,.32)*rim;
    tint += vec3(.075,.164,.22)*innerRing + vec3(.155,.266,.29)*power*aperture;
    tint *= 1.0 + (.43*fins-.23)*falloff;
    tint *= vane ? .39+.32*core : 1.0;
    tint += vec3(.026,.074,.12) * pow(edge,3.0);
    flux = (.51 + 1.86*power + .32*WarpActive)
         * (.24 + .96*core + .66*rim + .25*innerRing + .63*fins*falloff);
    if (vLocal.z > .039) {
        tint = mix(vec3(.043,.18,.42),vec3(.63,.84,.96),1.0-smoothstep(.01,.091,length(shell.xy)));
        flux = .64 + power * 1.9;
    }
    return tint;
}

void main() {
    vec3 normal = normalize(vNormal);
    // Isolate the physical detail sheets in film A/Bs. Keep the common
    // material's original albedo and packed data unchanged between takes.
    float baseDetail = Cinematic == 0 ? HullTextureStrength : .24;
    vec3 base = clamp(texture(AlbedoMap, vUv).rgb * 4.20, vec3(.35), vec3(1.45));
    vec3 albedo = vColor.rgb * mix(vec3(1.0), base, baseDetail);
    vec3 mr = texture(MetallicRoughnessMap, vUv).rgb;
    float metallic = clamp(mr.r * .95, 0.0, .72);
    float roughness = clamp(vMaterial.y * (.86 + mr.g * .40), .34, .97);
    float occlusion = mix(.72, 1.0, mr.b);
    float emission = vMaterial.x * texture(EmissiveMap, vUv).r;
    float kind = vMaterial.z;
    bool windowPane = kind == 24.0 || kind == 25.0;
    if (Cinematic == 0 && kind >= 18.0) {
        if (kind == 29.0) kind = 1.0;
        else kind = windowPane ? 4.0 : (kind == 21.0 ? 12.0 : 0.0);
    }

    // Derivative tangent frame keeps the normal map usable without adding another vertex attribute.
    vec3 dp1 = dFdx(vWorld), dp2 = dFdy(vWorld);
    vec2 duv1 = dFdx(vUv), duv2 = dFdy(vUv);
    float det = duv1.x * duv2.y - duv1.y * duv2.x;
    // Keep mirrored UVs right side up. A fixed determinant cutoff flips the
    // brush at a different viewing distance for each capture resolution.
    vec3 tangent = (dp1 * duv2.y - dp2 * duv1.y) * sign(det);
    tangent -= normal * dot(normal, tangent);
    float handedness = dot(cross(dp1, dp2), normal) * det < 0.0 ? -1.0 : 1.0;
    if (dot(tangent,tangent) < 1e-28) {
        tangent = cross(normal, abs(normal.y) < .9 ? vec3(0,1,0) : vec3(1,0,0));
    }
    tangent = normalize(tangent);
    vec3 bitangent = cross(normal, tangent) * handedness;
    vec3 tangentNormal = texture(NormalMap, vUv).xyz * 2.0 - 1.0;
    // The retained normal map is microstructure, not the new albedo panel layout.
    tangentNormal.xy *= Cinematic != 0 ? .08 : .18;
    normal = normalize(mat3(tangent, bitangent, normal) * normalize(tangentNormal));

    // Broad physical paneling is baked into OBJ material bands; shader seams add only large, readable structure.
    if (Cinematic == 0 && kind < .5 && ObjectKind == 0) {
        float saucerR = length(vLocal.xz - vec2(0.0, 0.304));
        float saucerAngle = atan(vLocal.x, vLocal.z - 0.304);
        if (vLocal.y > 0.04 && saucerR < 0.28) {
            float sectorSeam = panelLine(saucerAngle + 3.14159265, 0.39269908, 0.045);
            float ringA = 1.0 - smoothstep(0.0018, 0.0045, abs(saucerR - 0.179));
            float ringB = 1.0 - smoothstep(0.0020, 0.0050, abs(saucerR - 0.237));
            float tile = step(0.52, fract(saucerAngle / 0.39269908
                             + floor(saucerR * 11.0) * 0.37));
            float seamStrength = Cinematic != 0 ? .48 : 1.0;
            albedo *= 1.0 + (-0.06 + 0.08 * tile) * seamStrength;
            albedo *= 1.0 - min(0.27, sectorSeam * 0.10 + ringA * 0.15 + ringB * 0.18) * seamStrength;
        }
        if (abs(vLocal.x) < 0.105 && vLocal.y < 0.02 && vLocal.z < .232 && vLocal.z > -.182) {
            float axis = mix(-.051, -.0735, smoothstep(-.12, .12, vLocal.z));
            float angle = atan(vLocal.x, vLocal.y - axis);
            albedo *= 1.0 - panelLine(angle + 3.14159265, 0.52359878, 0.07) * 0.11;
            albedo *= 1.0 - panelLine(vLocal.z + 0.06, 0.135, 0.07) * 0.07;
        }
    }

    if (kind > 1.5 && kind < 2.5) {
        float pulse = 0.82 + 0.18 * sin(Time * 7.5 + vLocal.z * 42.0);
        float grid = panelLine(vLocal.z + 0.54, 0.024, 0.12);
        albedo *= 0.72 + 0.28 * grid;
        emission *= pulse * (0.82 + WarpCharge * 0.15 + WarpActive * 0.20);
        if (Cinematic != 0) {
            // Slotted quartz tube behind the metal louvres. Charge travels
            // toward the nozzles, leaving a hot filament behind the front.
            // Cross-section angle of the recessed belt. The duct louvers sit above it.
            float z = vLocal.z;
            float axis = .049 + .082 * (z + .60) + .004 * smoothstep(-.09, -.018, z);
            float belt = -.44 + .36 * smoothstep(-.35, -.025, z);
            float angle = atan(vLocal.y - axis, abs(abs(vLocal.x) - Nozzle.x));
            float across = angle > .40 ? .18 : min(abs(angle - belt) / .091, 1.0);
            float filament = exp(-across * across * 14.0);
            float front = smoothstep(.0, .76, WarpCharge);
            float distanceToFront = (vLocal.z + .03) / .50 + front;
            float current = smoothstep(-.13, .09, distanceToFront) * smoothstep(.0, .25, WarpCharge);
            float pulseFront = exp(-60.0 * distanceToFront * distanceToFront);
            float channel = .23 + .70 * filament + .23 * cos(across * 14.0);
            albedo = mix(vec3(.014,.065,.19), vec3(.063,.35,.91), channel * .61 + current * .36);
            albedo = mix(vec3(.012,.023,.037) * (.7 + channel*.43), albedo, current);
            albedo += vec3(.20,.30,.32) * filament * current;
            emission = (.32 + channel) * (.014 + 2.35 * current + 3.4 * pulseFront * WarpCharge);
        }
        roughness = 0.46;
        metallic *= .22;
    } else if (kind == 3.0 || kind == 14.0) {
        albedo = collectorGlass(kind == 14.0, emission);
        metallic = .065;
        roughness = .23;
    } else if (kind > 3.5 && kind < 4.5) {
        emission *= 0.82;
        metallic *= .18;
    } else if (kind > 4.5 && kind < 5.5) {
        albedo *= 0.72;
        emission *= 0.50;
        metallic *= .20;
    } else if (kind > 5.5 && kind < 6.5) {
        bool mainDish = vLocal.y < -.035;
        float r = mainDish ? length(vLocal.xy - vec2(0,-.0735)) / .033
                           : length(vLocal.xz - vec2(0,.304)) / .027;
        float ring = exp(-pow(abs(r-.45)*18.0,2.0));
        float lens = 1.0 - smoothstep(.05,.64,r);
        float edge = 1.0 - smoothstep(.76,1.04,r);
        albedo = vec3(.023,.035,.108) + vec3(.042,.082,.48)*edge + vec3(.27,.34,.28)*lens;
        emission = (.17*edge + .57*lens + ring*.82 + .035) * (mainDish ? 1.0 : .52);
        if (mainDish) {
            // Cool winding with a narrow, hotter feed. The ribs use separate metal materials.
            float ribs = panelLine(r, .035, .12);
            float windings = smoothstep(.53,.61,r) * (1.0 - smoothstep(.91,.99,r));
            float rim = exp(-pow(abs(r-.86)*28.0, 2.0));
            float feed = 1.0 - smoothstep(.06, .28, r);
            albedo = mix(vec3(.018,.055,.14), vec3(.032,.21,.52), edge);
            albedo += vec3(.08,.15,.22)*rim + vec3(.35,.45,.36)*ring;
            albedo = mix(albedo, vec3(.68,.89,1.0), feed);
            emission = .12 + .16*edge + .54*ring + .23*rim + 1.3*feed;
            emission *= 1.0 - .48*ribs*windings;
        } else {
            albedo = mix(vec3(.013,.044,.086), vec3(.085,.29,.51), lens);
            emission = .055 + .31*lens + .08*ring;
        }
        emission *= 1.0 + .22*WarpCharge;
        roughness = .23;
        metallic = .15;
    } else if (kind > 6.5 && kind < 7.5) {
        if (Cinematic != 0) {
            float bar = panelLine(vLocal.x, .0032, .15);
            albedo = mix(vec3(.036,.021,.018), vec3(.72,.19,.034), ImpulsePower) * (1.0 - .35 * bar);
            emission = .004 + ImpulsePower * (1.42 - .55 * bar);
        } else {
            emission *= 0.70 - WarpActive * 0.18;
        }
        metallic *= .28;
    } else if (kind > 9.5 && kind < 10.5) {
        float throttle = Cinematic != 0 ? ShuttlePower : 1.0;
        float r = length((vLocal.xy - vec2(sign(vLocal.x)*.00405, -.001152)) / vec2(.27,.32));
        float core = 1.0 - smoothstep(.0001, .0017, r);
        emission = .009 + throttle * (1.45 + 2.55 * core);
        albedo = mix(vec3(.04,.48,1.0), vec3(.52,.91,1.0), core) * (.045 + .955 * throttle);
        metallic *= .25;
    } else if (kind > 10.5 && kind < 11.5) {
        vec2 centre = vec2(sign(vLocal.x) * Nozzle.x, Nozzle.y);
        float r = length((vLocal.xy - centre) / vec2(.019, .0135));
        float hot = 1.0 - smoothstep(.03, .43, r);
        float glow = exp(-pow(abs(r - .695) * 12.0, 2.0));
        float power = smoothstep(.0, .78, WarpCharge) + .40 * WarpActive;
        emission = (Cinematic != 0 ? .004 : .075) + power * (1.15 + 1.78 * glow + 3.7 * hot);
        albedo = mix(vec3(.018,.24,.66), vec3(.29,.82,1.0), .68 * glow + hot);
        float idle = Cinematic != 0 ? .17 + .10 * glow : .075;
        albedo *= mix(idle,1.0,smoothstep(.0, .38, WarpCharge));
    } else if (kind > 15.5 && kind < 16.5) {
        metallic = .63;
        roughness = .46;
        albedo += vec3(.012,.061,.145) * WarpCharge;
        emission = .25 * WarpCharge;

    }

    float grain = fract(sin(dot(vLocal * 93.0, vec3(12.9898, 78.233, 37.719))) * 43758.5453);
    if (Cinematic == 0) {
        albedo *= 0.94 + grain * 0.10;
    } else if (windowPane) {
        normal = normalize(vNormal);
        float lamp;
        vec3 interior = cabin(normal, kind == 25.0, abs(duv1) + abs(duv2), lamp);
        albedo = vColor.rgb * interior;
        emission = vMaterial.x * (.91 + 1.2*lamp);
        roughness = .23;
        metallic = .045;
        occlusion = 1.0;
    } else if (kind < .5 || kind == 15.0 || kind >= 18.0) {
        // Neutral paint over metal, rather than blue plastic. Mipmapped plate variation supplies
        // detail; no per-fragment grain or contrasty noise to swim past a close camera.
        float grey = dot(albedo, vec3(.2126, .7152, .0722));
        albedo = mix(albedo, vec3(grey) * vec3(1.04, 1.01, .98), .58);
        metallic = mix(.28, .62, mr.r);
        roughness = clamp(roughness * .78, .30, .62);
    }
    if (Cinematic != 0) {
        vec3 weights = pow(abs(normalize(vModelNormal)), vec3(8.0));
        weights /= dot(weights, vec3(1.0));
        vec3 p = vLocal * MetresPerUnit;
        vec3 dx = dFdx(p), dy = dFdy(p);
        bool equipment = kind == 8.0 || kind == 9.0 || kind == 12.0 || kind == 13.0;
        float detail = HullTextureStrength;
        float reliefM = .009;
        vec3 texel = vec3(1.0);
        vec3 plate = vec3(0.0);
        if (kind == 27.0) {
            // Dedicated UVs point down the run, even for the vertical lift shaft.
            texel = textureGrad(ConduitDetail, vUv, duv1, duv2).rgb * 4.74;
            roughness = .51;
            metallic = .57;
            reliefM = .066;
        } else if (kind == 28.0) {
            texel = skin(BlanketDetail, p, dx, dy, weights, 6.0) * 4.31;
            roughness = .42;
            metallic = .62;
            reliefM = .008;
            detail *= .91;
        } else if (kind == 26.0) {
            // Follow the swept spar continuously across the root and web.
            vec2 span = vec2(sign(p.x)*.60,.80);
            vec2 uv = vec2(p.z, dot(p.xy,span)) / vec2(29.0,23.0);
            vec2 du = vec2(dx.z,dot(dx.xy,span)) / vec2(29.0,23.0);
            vec2 dv = vec2(dy.z,dot(dy.xy,span)) / vec2(29.0,23.0);
            float lane = smoothstep(.20,.30,abs(fract(uv.y*.56)-.5));
            vec3 rails = textureGrad(PressureDetail,uv,du,dv).rgb * 1.89;
            vec3 plates = textureGrad(AlloyDetail,uv*.72,du*.72,dv*.72).rgb * 2.51;
            texel = mix(plates,rails,.18+.78*lane);
            metallic = .23;
            roughness = .44;
            reliefM = .009;
        } else if (kind == 18.0) {
            texel = skin(PressureDetail, p, dx, dy, weights, 20.0) * 1.89;
            metallic = .24;
            roughness = .42;
            reliefM = .015;
        } else if (kind == 19.0) {
            texel = skin(BerthDetail, p, dx, dy, weights, 32.0) * 1.81;
            roughness = .57;
            metallic = .14;
            reliefM = .021;
            detail *= .77;
        } else if (kind == 20.0) {
            texel = skin(RadiatorDetail, p, dx, dy, weights, 12.0) * 15.0;
            roughness = .65;
            metallic = .41;
            reliefM = .018;
        } else if (kind == 21.0) {
            texel = skin(DeckDetail, p, dx, dy, weights, 8.0) * 15.54;
            metallic = .19;
            roughness = .39;
            reliefM = .005;
        } else if (kind == 22.0 || kind == 15.0) {
            texel = kind == 22.0 ? textureGrad(EngineDetail, vUv, duv1, duv2).rgb
                                 : skin(EngineDetail, p, dx, dy, weights, 14.0);
            texel *= 2.57;
            metallic = kind == 15.0 ? .49 : .36;
            roughness = .375;
            reliefM = .006;
            detail *= .64;
        } else if (equipment) {
            texel = skin(ServiceDetail, p, dx, dy, weights, ObjectKind == 1 ? 5.7 : 17.0) * 14.54;
            metallic = kind == 13.0 ? .68 : .27;
            detail *= .84;
        } else if (kind == 0.0 || kind == 23.0 || kind == 29.0 || (ObjectKind == 1 && kind == 1.0)) {
            texel = skin(AlloyDetail, p, dx, dy, weights, ObjectKind == 1 ? 6.8 : 46.0) * 2.51;
            detail *= .77;
            if (kind == 23.0 || kind == 29.0) {
                vec2 axes = vec2(1.0134, .9868);
                plate = saucerPlating((p.xz - vec2(0,.304 * MetresPerUnit)) * axes, dx.xz * axes, dy.xz * axes);
                // Ink and ceramic follow the same physical joints. The pigment
                // masks the pearl flake but keeps the substrate's relief.
                bool ink = kind == 29.0;
                float pearl = ink ? 0.0 : plate.x;
                metallic = ink ? .025 : .17 + pearl * .055;
                roughness = (ink ? .49 : .435 - pearl * .096) + plate.y * .11;
                texel *= (vec3(1.0) + pearl * vec3(.208, .232, .266)) * (1.0 - .57 * plate.y);
                texel *= 1.0 - .075 * plate.z;
            }
        } else {
            detail = 0.0;
        }
        // Derive shallow, mip-filtered relief from the same seams that drive
        // wear and occlusion. Keep highlights from sparkling at grazing angles.
        float relief = clamp(dot(texel, vec3(.2126, .7152, .0722)), .0, 1.45);
        float height = (relief * reliefM - .006 * plate.y - .003 * plate.z) / MetresPerRenderUnit;
        vec3 r1 = cross(dp2, normal), r2 = cross(normal, dp1);
        float area = dot(dp1, r1);
        vec3 gradient = sign(area) * (dFdx(height)*r1 + dFdy(height)*r2) / max(abs(area), 1e-13);
        if (detail > 0.0) {
            albedo *= mix(vec3(1.0), clamp(texel, .09, 2.15), detail);
            occlusion *= mix(1.0, smoothstep(.02, .82, relief), detail * .58);
            float polish = (.96 - relief) * .19;
            roughness = clamp(roughness + detail * (polish + min(.09, dot(gradient,gradient)*.24)), .27, .78);
            normal = normalize(normal - detail * gradient / max(1.0, length(gradient) * 2.5));
        }
    }
    // Alpha carries emissive strength to the reflective shadow map.
    outSurface = vec4(albedo, emission);
    outNormal = vec4(normal, float(ObjectKind));
    outPbr = vec4(metallic, roughness, occlusion, max(emission, 0.0));
}
