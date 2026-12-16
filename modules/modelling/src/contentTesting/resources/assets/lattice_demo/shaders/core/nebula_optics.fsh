#version 150
in vec2 texCoord;
uniform sampler2D Scene;
uniform sampler2D Glow;
uniform sampler2D Halo;
uniform float EdgeStrength;
uniform float BloomStrength;
uniform float GrainStrength;
uniform float FilmFrame;
out vec4 fragColor;

#moj_import <lattice_demo:nebula_film.glsl>
#moj_import <lattice_demo:nebula_edge_resolve.glsl>

// Five-tap Gaussian per axis, folded into bilinear pairs.
vec3 scatter(sampler2D layer, vec2 width) {
    vec2 stepUV = width / vec2(textureSize(layer, 0));
    vec3 sum = vec3(0.0);
    for (int y = -1; y <= 1; ++y) {
        for (int x = -1; x <= 1; ++x) {
            vec2 tap = vec2(x, y);
            vec2 weight = mix(vec2(.375), vec2(.3125), abs(tap));
            sum += readScene(layer, texCoord + 1.2 * tap * stepUV, 1.0 / vec2(textureSize(layer, 0))) * weight.x * weight.y;
        }
    }
    return sum;
}

// A faint horizontal shoulder only forms around high-energy sources. The halo
// buffer carries the wide footprint, so the streak doesn't alias at UHD.
vec3 anamorphic(vec2 uv) {
    vec2 px = 1.0 / vec2(textureSize(Halo, 0));
    vec3 sum = vec3(0.0);
    for (int j = 1; j <= 6; ++j) {
        float t = float(j);
        vec2 dx = vec2(.0016*t*t, 0.0);
        vec3 pair = readScene(Halo, uv-dx, px) + readScene(Halo, uv+dx, px);
        float gain = smoothstep(.22, 1.35, max(pair.r, max(pair.g, pair.b)));
        sum += pair * (gain * exp2(-.52*t));
    }
    return min(sum, vec3(6.0)) * vec3(.005,.008,.012);
}

float grainNoise(vec2 p, float frame) {
    vec3 v = fract(vec3(p,frame)*vec3(.1031,.1030,.0973));
    v += dot(v, v.yzx + 33.33);
    return fract((v.x+v.y)*v.z);
}

void main() {
    vec3 scene = resolveEdges(Scene, texCoord, EdgeStrength);
    vec3 glow = scatter(Glow, vec2(1.10, .92));
    vec3 halo = scatter(Halo, vec2(1.38, .91));
    // Warm film halation stays close to the source. Keep the outer halo neutral.
    vec3 scatterLight = glow * vec3(.134, .117, .112) + .073 * halo;
    vec3 lens = scatterLight + anamorphic(texCoord);
    vec3 film = scene * .973 + BloomStrength * lens;
    vec2 p = (texCoord - .5) * vec2(1.15, 1.0);
    film *= .75 * (1.0 - .19 * smoothstep(.07, .56, dot(p, p)));
    float peak = max(film.r, max(film.g, film.b));
    float luma = dot(film, vec3(.2126,.7152,.0722));
    film = mix(film, vec3(luma), .26 * smoothstep(1.25, 5.0, peak));
    vec3 display = pow(filmic(film), vec3(1.0 / 2.2));
    float density = dot(display, vec3(.2126,.7152,.0722));
    vec3 tint = mix(vec3(.985,1.0,1.025),vec3(1.012,1.0,.978),smoothstep(.12,.75,density));
    float grain = grainNoise(gl_FragCoord.xy, FilmFrame) - grainNoise(gl_FragCoord.yx+17.0, FilmFrame);
    float dither = fract(52.982 * fract(dot(gl_FragCoord.xy, vec2(.06711056, .00583715)))) - .5;
    // Keep the display trim independent of scene exposure, bloom and quantization noise.
    display = .90 * display * tint + GrainStrength * grain * (4.0*density*(1.0-density));
    fragColor = vec4(clamp(display + dither / 255.0, 0.0, 1.0), 1.0);
}
