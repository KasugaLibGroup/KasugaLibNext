#version 150

uniform sampler2D SceneSampler;
uniform sampler2D DepthSampler;
uniform mat4 InverseViewProjection;
uniform vec3 Eye;
uniform float Time;
in vec2 texCoord;
out vec4 fragColor;

const int STEPS = 56;

vec3 positionAt(float depth) {
    vec4 position = InverseViewProjection * vec4(texCoord * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return Eye + position.xyz / position.w;
}

float distanceToBeam(vec3 point, vec3 source, vec3 axis, float width, float spread) {
    vec3 offset = point - source;
    float along = dot(offset, axis);
    float radius = width + spread * max(along, 0.0);
    float border = length(offset - axis * along) / radius;
    return (1.0 - smoothstep(.51, 1.15, border))
        * smoothstep(-.3, .4, along) * (1.0 - smoothstep(14.0, 17.0, along));
}

void main() {
    vec4 scene = texture(SceneSampler, texCoord);
    vec3 origin = positionAt(0.0);
    vec3 segment = positionAt(texture(DepthSampler, texCoord).r) - origin;
    vec3 ray = normalize(segment);
    float span = min(42.0, length(segment));
    float stride = span / float(STEPS);
    vec3 light = vec3(0.0);
    float transmission = 1.0;
    for (int step = 0; step < STEPS; step++) {
        vec3 point = origin + ray * ((float(step) + .5) * stride);
        if (point.y < 66.0 || point.y > 81.2 || abs(point.x) > 12.0 || point.z < -4.0 || point.z > 28.0) continue;
        float ceiling = 0.0;
        float window = 0.0;
        for (int index = 0; index < 3; index++) {
            float z = 9.0 + 7.0 * float(index);
            ceiling += distanceToBeam(point, vec3(.5, 81.0, z), vec3(-.283, -.955, .088), .69, .027);
            window += distanceToBeam(point, vec3(12.0, 76.0, z - 1.0), vec3(-.844, -.486, .218), .73, .044);
        }
        float drift = .75 + .25 * sin(dot(point, vec3(.71, -.51, .38)) + Time * .26)
                                      * sin(dot(point, vec3(.26, .67, -.82)) - Time * .18);
        float density = drift * (.014 + .019 * exp(-(point.y - 66.0) * .36));
        float retained = exp(-density * stride);
        vec3 scatter = vec3(.013, .044, .077) + ceiling * vec3(1.65, 1.53, 1.27) + window * vec3(1.24, .54, .14);
        light += transmission * (1.0 - retained) * scatter;
        transmission *= retained;
    }
    vec3 linearScene = pow(max(scene.rgb, vec3(0)), vec3(2.2));
    fragColor = vec4(pow(linearScene * transmission + light, vec3(1.0 / 2.2)), scene.a);
}
