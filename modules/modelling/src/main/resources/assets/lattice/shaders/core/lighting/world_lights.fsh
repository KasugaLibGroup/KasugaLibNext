#version 150

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform samplerBuffer LightSampler;
uniform mat4 InverseViewProjection;
uniform int LightCount;
uniform int MaskTexels;
uniform int TileSize;
uniform int PointLightsOnly;
uniform int VolumeSteps;
uniform float RainLevel;
// 0 full resolution, 1 integrate half-resolution fog, 2 composite with full-resolution lighting.
uniform int VolumeMode;
uniform sampler2D VolumeSampler;
uniform sampler2D SolidShadow;
uniform sampler2D FirstShadow;
uniform sampler2D SecondShadow;
uniform ivec4 ShadowLights;
in vec2 texCoord;
out vec4 fragColor;

const float PI = 3.14159265359;
const int VOLUME_STEPS = 48;

vec3 positionAt(vec2 uv, float depth) {
    vec4 point = InverseViewProjection * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return point.xyz / point.w;
}

vec3 neighbor(vec2 uv) {
    return positionAt(uv, texture(DepthSampler, uv).r);
}

// Choose the neighbor on the same surface to avoid normals spanning a depth discontinuity.
vec3 surfaceNormal(vec3 position) {
    vec2 pixel = 1.0 / vec2(textureSize(DepthSampler, 0));
    vec3 left = position - neighbor(texCoord - vec2(pixel.x, 0));
    vec3 right = neighbor(texCoord + vec2(pixel.x, 0)) - position;
    vec3 down = position - neighbor(texCoord - vec2(0, pixel.y));
    vec3 up = neighbor(texCoord + vec2(0, pixel.y)) - position;
    vec3 dx = dot(left, left) < dot(right, right) ? left : right;
    vec3 dy = dot(down, down) < dot(up, up) ? down : up;
    vec3 normal = cross(dx, dy);
    normal /= max(length(normal), 0.000001);
    return dot(normal, -position) < 0.0 ? -normal : normal;
}

float attenuation(vec3 offset, float range) {
    float squared = dot(offset, offset);
    float cutoff = max(0.0, 1.0 - squared / (range * range));
    return cutoff * cutoff / (1.0 + squared);
}

float diffuse(vec3 offset, vec3 normal, float range) {
    return max(dot(normal, offset / max(length(offset), 0.0001)), 0.0) * attenuation(offset, range);
}

vec3 areaIrradiance(vec3 position, vec3 normal, vec4 center, vec4 radiance, vec4 axisU, vec4 axisV, bool twoSided) {
    // The axes may be sheared. The sum of their half lengths bounds every sample.
    vec3 delta = center.xyz - position;
    float reach = center.w + length(axisU.xyz) * axisU.w + length(axisV.xyz) * axisV.w;
    if (dot(delta, delta) > reach * reach) return vec3(0.0);
    vec3 emitterNormal = cross(axisU.xyz, axisV.xyz);
    if (!twoSided && dot(emitterNormal, delta) >= 0.0) return vec3(0.0);
    float areaScale = length(emitterNormal);
    emitterNormal /= max(areaScale, 0.000001);
    // The emitter cosine numerator is constant on a planar panel. Combining
    // the two cosine denominators avoids two normalizations per sample.
    float emission = abs(dot(emitterNormal, delta));
    float inverseRangeSquared = 1.0 / (center.w * center.w);
    vec3 u = axisU.xyz * axisU.w;
    vec3 v = axisV.xyz * axisV.w;
    float result = 0.0;
    // Deterministic rectangular quadrature, with intensity interpreted as emitter radiance.
    for (int y = 0; y < 4; y++) {
        for (int x = 0; x < 4; x++) {
            vec2 samplePosition = (vec2(x, y) + 0.5) * 0.5 - 1.0;
            vec3 offset = delta + u * samplePosition.x + v * samplePosition.y;
            float d2 = dot(offset, offset);
            float cutoff = max(0.0, 1.0 - d2 * inverseRangeSquared);
            result += max(dot(normal, offset), 0.0) * cutoff * cutoff
                    / (max(d2, 1e-8) * (1.0 + d2));
        }
    }
    float area = 4.0 * axisU.w * axisV.w * areaScale;
    return radiance.rgb * radiance.a * result * emission * area / 16.0;
}

struct LightShape {
    mat3 basis;
    vec2 slopes;
    int shadow;
    int grid;
    int size;
    float baseRadius;
    bool surfaceLighting;
    bool gaussianBeam;
    vec3 boundsMin;
    vec3 boundsMax;
    bool hasBounds;
};

LightShape readShape(int base, bool spot, int address, vec4 extra) {
    LightShape shape = LightShape(mat3(1.0), vec2(0.0), -1, 0, 0, extra.x, extra.y > 0.5, extra.z > 0.5,
            vec3(0.0), vec3(0.0), false);
    if (spot) {
        for (int i = 0; i < 4; ++i) {
            if (ShadowLights[i] == base / 6) shape.shadow = i;
        }
    }
    if (!spot && address == 0) return shape;
    vec4 u = texelFetch(LightSampler, base + 2);
    vec4 v = texelFetch(LightSampler, base + 3);
    shape.basis = mat3(u.xyz, v.xyz, cross(u.xyz, v.xyz) * sign(v.w));
    if (spot) shape.slopes = vec2(u.w, abs(v.w));
    if (address != 0) {
        vec4 header = texelFetch(LightSampler, address);
        shape.size = int(header.x);
        shape.grid = address + 2;
        // Header y is the mask kind: 1 projects a 2D mask, 0 stores a 3D volume
        // whose tight non-zero bounds shrink the raymarch interval.
        if (header.y < 0.5) {
            vec4 bounds = texelFetch(LightSampler, address + 1);
            shape.hasBounds = true;
            shape.boundsMin = vec3(header.z, header.w, bounds.x);
            shape.boundsMax = vec3(bounds.y, bounds.z, bounds.w);
        }
    }
    return shape;
}

float maskValue(int grid, int index) {
    return texelFetch(LightSampler, grid + index / 4)[index % 4];
}

float maskSlice(LightShape shape, int index, vec2 f) {
    int row = index + shape.size;
    float bottom = mix(maskValue(shape.grid, index), maskValue(shape.grid, index + 1), f.x);
    float top = mix(maskValue(shape.grid, row), maskValue(shape.grid, row + 1), f.x);
    return mix(bottom, top, f.y);
}

float sampleMask(LightShape shape, vec3 local) {
    vec3 p = clamp(0.5 * local + 0.5, 0.0, 1.0) * float(shape.size - 1);
    ivec3 cell = min(ivec3(p), ivec3(shape.size - 2));
    vec3 f = p - vec3(cell);
    int index = cell.x + shape.size * (cell.y + shape.size * cell.z);
    float first = maskSlice(shape, index, f.xy);
    if (shape.slopes.y > 0.0) return first;
    return mix(first, maskSlice(shape, index + shape.size * shape.size, f.xy), f.z);
}

float shapeWeight(LightShape shape, vec3 local, float range) {
    if (shape.slopes.y == 0.0) {
        if (shape.grid == 0) return 1.0;
        vec3 normalized = local / range;
        if (shape.hasBounds && (any(lessThan(normalized, shape.boundsMin))
                || any(greaterThan(normalized, shape.boundsMax)))) return 0.0;
        return sampleMask(shape, normalized);
    }
    if (local.z <= 0.0) return 0.0;
    float radius = length(local.xy);
    vec2 edges = shape.baseRadius + shape.slopes * local.z;
    if (radius >= edges.y) return 0.0;
    float weight = 1.0;
    if (edges.x < edges.y) weight -= smoothstep(edges.x, edges.y, radius);
    if (shape.gaussianBeam) {
        float r = radius / edges.y;
        weight *= exp(-5.5 * r * r);
    }
    if (shape.grid != 0) weight *= sampleMask(shape, vec3(local.xy / edges.y, -1.0));
    return weight;
}

// Each tap compares actual light-space distance. The nearest opaque hit is
// independent of the peel budget, so glass cannot hide an opaque wall.
float shadowTap(ivec2 pixel, float z) {
    float solid = texelFetch(SolidShadow, pixel, 0).r;
    if (solid > 0.0 && z > solid) return 0.0;
    vec2 first = texelFetch(FirstShadow, pixel, 0).rg;
    if (first.y == 0.0 || z <= first.x) return 1.0;
    vec2 second = texelFetch(SecondShadow, pixel, 0).rg;
    return (1.0 - first.y) * (z > second.x ? 1.0 - second.y : 1.0);
}

float visibility(LightShape shape, vec3 local, bool filterSurface) {
    if (shape.shadow < 0) return 1.0;
    int side = textureSize(SolidShadow, 0).x / 2;
    ivec2 origin = ivec2(shape.shadow % 2, shape.shadow / 2) * side;
    // The shadow camera sits at the truncated cone's virtual apex, so receivers in the
    // widened beam project inside the atlas and depths compare apex-relative distance.
    vec2 uv = 0.5 + 0.5 * local.xy / (shape.baseRadius + local.z * shape.slopes.y);
    vec2 point = clamp(uv * float(side) - 0.5, vec2(0.0), vec2(float(side - 1)));
    float depth = local.z + (shape.slopes.y > 0.0 ? shape.baseRadius / shape.slopes.y : 0.0);
    // Half-float quantization and the projected footprint of one texel.
    float z = depth - max(0.002, depth * (0.001 + 2.0 * shape.slopes.y / float(side)));
    if (!filterSurface) return shadowTap(origin + ivec2(point + 0.5), z);
    ivec2 a = min(ivec2(point), ivec2(side - 2));
    vec2 f = point - vec2(a);
    a += origin;
    return mix(mix(shadowTap(a, z), shadowTap(a + ivec2(1, 0), z), f.x),
               mix(shadowTap(a + ivec2(0, 1), z), shadowTap(a + ivec2(1, 1), z), f.x), f.y);
}

// Intersect the ray with the square pyramid enclosing the cone. Even a narrow shaft
// gets the full sample budget and rays entirely outside it skip the march.
bool clipPlane(float distanceToPlane, float slope, inout float start, inout float finish) {
    if (slope > 0.0) start = max(start, -distanceToPlane / slope);
    else if (slope < 0.0) finish = min(finish, -distanceToPlane / slope);
    else if (distanceToPlane < 0.0) return false;
    return finish > start;
}

// Slab clip the ray against the tight bounds of a volume mask's non-zero voxels.
bool clipBounds(vec3 origin, vec3 ray, vec3 low, vec3 high, inout float start, inout float finish) {
    for (int axis = 0; axis < 3; axis++) {
        float o = origin[axis];
        float r = ray[axis];
        if (abs(r) < 1e-8) {
            if (o < low[axis] || o > high[axis]) return false;
            continue;
        }
        float t0 = (low[axis] - o) / r;
        float t1 = (high[axis] - o) / r;
        start = max(start, min(t0, t1));
        finish = min(finish, max(t0, t1));
    }
    return finish > start;
}

float interleavedGradientNoise(vec2 pixel) {
    return fract(52.9829189 * fract(dot(pixel, vec2(0.06711056, 0.00583715))));
}

vec4 volume(vec3 origin, vec3 ray, float sceneDistance, vec4 center, vec4 radiance,
            float density, float anisotropy, LightShape shape) {
    vec3 offset = origin - center.xyz;
    float along = dot(offset, ray);
    float discriminant = along * along - dot(offset, offset) + center.w * center.w;
    if (discriminant <= 0.0 || density <= 0.0) return vec4(0.0);
    float root = sqrt(discriminant);
    float start = max(0.0, -along - root);
    float finish = min(sceneDistance, -along + root);
    if (finish <= start) return vec4(0.0);
    vec3 localOrigin = offset * shape.basis;
    vec3 localRay = ray * shape.basis;
    if (shape.slopes.y > 0.0) {
        float z = localOrigin.z * shape.slopes.y;
        float dz = localRay.z * shape.slopes.y;
        if (!clipPlane(z - localOrigin.x + shape.baseRadius, dz - localRay.x, start, finish)) return vec4(0.0);
        if (!clipPlane(z + localOrigin.x + shape.baseRadius, dz + localRay.x, start, finish)) return vec4(0.0);
        if (!clipPlane(z - localOrigin.y + shape.baseRadius, dz - localRay.y, start, finish)) return vec4(0.0);
        if (!clipPlane(z + localOrigin.y + shape.baseRadius, dz + localRay.y, start, finish)) return vec4(0.0);
    } else if (shape.hasBounds) {
        if (!clipBounds(localOrigin / center.w, localRay / center.w, shape.boundsMin, shape.boundsMax,
                start, finish)) return vec4(0.0);
    }
    int steps = VolumeSteps > 0 ? VolumeSteps : VOLUME_STEPS;
    float stepLength = (finish - start) / float(steps);
    // Stratified sampling: one jittered sample per step never passes the clipped endpoint.
    float jitter = interleavedGradientNoise(gl_FragCoord.xy);
    float transmittance = 1.0;
    // Soften the near-field peak of a Gaussian beam without changing direct light attenuation.
    float softeningSquared = shape.gaussianBeam ? 25.0 : 1.0;
    float scattered = 0.0;
    float g2 = anisotropy * anisotropy;
    float inverseRangeSquared = 1.0 / (center.w * center.w);
    float opticalDepth = 0.0;
    for (int step = 0; step < steps; step++) {
        float distanceAlongRay = start + (float(step) + jitter) * stepLength;
        vec3 local = localOrigin + localRay * distanceAlongRay;
        float weight = shapeWeight(shape, local, center.w);
        if (weight <= 0.0) continue;
        vec3 toLight = -offset - ray * distanceAlongRay;
        float d2 = dot(toLight, toLight);
        float radial = max(0.0, 1.0 - d2 * inverseRangeSquared);
        float falloff = radial * radial;
        float extinction = density * falloff * weight * stepLength;
        float segmentTransmittance = exp(-extinction);
        float cosine = dot(toLight, ray) * inversesqrt(max(d2, 1e-8));
        float phaseBase = max(0.01, 1.0 + g2 - 2.0 * anisotropy * cosine);
        scattered += visibility(shape, local, false) * transmittance * (1.0 - segmentTransmittance) * falloff
                * inversesqrt(phaseBase) / (phaseBase * (softeningSquared + d2));
        transmittance *= segmentTransmittance;
        opticalDepth += extinction;
        if (transmittance < 0.000001) break;
    }
    return vec4(scattered * radiance.rgb * radiance.a * ((1.0 - g2) / (4.0 * PI)), opticalDepth);
}

// Reconstruct fog using depth at the exact UVs used by the low-resolution pass.
// Reject taps across silhouettes; if all taps disagree, integrate this pixel directly.
vec4 reconstructVolume(float depth, vec3 position) {
    ivec2 size = textureSize(VolumeSampler, 0);
    vec2 point = texCoord * vec2(size) - 0.5;
    ivec2 corner = ivec2(floor(point));
    vec2 fraction = fract(point);
    vec4 sum = vec4(0.0);
    float weights = 0.0;
    float tolerance = max(0.02, length(position) * 0.03);
    for (int j = 0; j < 2; j++) {
        for (int i = 0; i < 2; i++) {
            ivec2 pixel = clamp(corner + ivec2(i, j), ivec2(0), size - 1);
            vec2 uv = (vec2(pixel) + 0.5) / vec2(size);
            float tapDepth = texture(DepthSampler, uv).r;
            if ((tapDepth < 0.999999) != (depth < 0.999999)) continue;
            float error = length(positionAt(texCoord, tapDepth) - position);
            vec2 factors = 1.0 - abs(vec2(i, j) - fraction);
            float weight = factors.x * factors.y * max(0.0, 1.0 - error / tolerance);
            weights += weight;
            sum += texelFetch(VolumeSampler, pixel, 0) * weight;
        }
    }
    return weights > 0.00001 ? sum / weights : vec4(0.0, 0.0, 0.0, -1.0);
}

void main() {
    vec4 scene = texture(SceneSampler, texCoord);
    float depth = texture(DepthSampler, texCoord).r;
    bool surface = VolumeMode != 1 && depth < 0.999999;
    vec3 position = positionAt(texCoord, depth);
    vec3 normal = surface ? surfaceNormal(position) : vec3(0.0);
    vec3 origin = positionAt(texCoord, 0.0);
    vec3 segment = position - origin;
    float sceneDistance = length(segment);
    vec3 ray = segment / max(sceneDistance, 0.0001);
    vec3 irradiance = vec3(0.0);
    vec3 scattering = vec3(0.0);
    float opticalDepth = 0.0;
    bool integrate = true;
    if (VolumeMode == 2) {
        vec4 fog = reconstructVolume(depth, position);
        if (fog.a >= 0.0) {
            integrate = false;
            scattering = fog.rgb;
            opticalDepth = fog.a;
        }
    }
    int count = LightCount;
    int start = 0;
    int listBase = 0;
    if (TileSize > 0) {
        ivec2 size = textureSize(DepthSampler, 0);
        ivec2 grid = (size + TileSize - 1) / TileSize;
        ivec2 tile = min(ivec2(texCoord * vec2(size)), size - 1) / TileSize;
        int headers = LightCount * 6 + MaskTexels;
        vec2 span = texelFetch(LightSampler, headers + tile.y * grid.x + tile.x).xy;
        start = int(span.x);
        count = int(span.y);
        listBase = headers + grid.x * grid.y;
    }
    // Direct point-only lists need no per-light type lookup or volume work.
    if (PointLightsOnly != 0 && TileSize == 0) {
        if (surface) {
            for (int index = 0; index < LightCount; index++) {
                vec4 center = texelFetch(LightSampler, index * 6);
                vec4 radiance = texelFetch(LightSampler, index * 6 + 1);
                irradiance += radiance.rgb * max(radiance.a, 0.0) * diffuse(center.xyz - position, normal, center.w);
            }
        }
        count = 0;
    }
    for (int index = 0; index < count; index++) {
        int lightIndex = index;
        if (TileSize > 0) {
            int slot = start + index;
            lightIndex = int(texelFetch(LightSampler, listBase + slot / 4)[slot % 4]);
        }
        int base = lightIndex * 6;
        vec4 center = texelFetch(LightSampler, base);
        vec4 radiance = texelFetch(LightSampler, base + 1);
        // A tiled point-only list also needs just the center and radiance texels.
        vec4 settings = PointLightsOnly != 0 ? vec4(0.0) : texelFetch(LightSampler, base + 4);
        vec4 extra = texelFetch(LightSampler, base + 5);
        if (radiance.a <= 0.0) continue;
        int type = int(settings.x + 0.5);
        if (type == 1) {
            if (surface) irradiance += areaIrradiance(position, normal, center, radiance,
                    texelFetch(LightSampler, base + 2), texelFetch(LightSampler, base + 3), settings.y > 0.5);
            continue;
        }
        if (type == 0) {
            if (surface) irradiance += radiance.rgb * radiance.a * diffuse(center.xyz - position, normal, center.w);
            continue;
        }
        LightShape shape = readShape(base, type == 3, int(settings.y), extra);
        if (surface && shape.surfaceLighting) {
            vec3 delta = position - center.xyz;
            vec3 local = delta * shape.basis;
            float weight = shapeWeight(shape, local, center.w);
            if (weight > 0.0) weight *= visibility(shape, local, true);
            irradiance += radiance.rgb * radiance.a * weight * diffuse(-delta, normal, center.w);
        }
        float density = mix(settings.z, extra.w, RainLevel);
        if (integrate && density > 0.0) {
            vec4 fog = volume(origin, ray, sceneDistance, center, radiance, density, settings.w, shape);
            scattering += fog.rgb;
            opticalDepth += fog.a;
        }
    }
    if (VolumeMode == 1) {
        fragColor = vec4(scattering, opticalDepth);
        return;
    }
    // Scene color is a screen-space albedo estimate; material G-buffer data is not required.
    vec3 linearScene = pow(max(scene.rgb, vec3(0.0)), vec3(2.2));
    vec3 lit = linearScene + max(linearScene, vec3(0.02)) * irradiance;
    lit = lit * exp(-opticalDepth) + scattering;
    fragColor = vec4(pow(max(lit, vec3(0.0)), vec3(1.0 / 2.2)), scene.a);
}
