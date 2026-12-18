#version 330 core

layout(location = 0) in vec3 Position;
layout(location = 1) in vec3 Normal;
layout(location = 2) in vec2 UV;
layout(location = 3) in vec4 Color;
layout(location = 4) in vec4 Material;

uniform mat4 ViewProjection;
uniform vec3 CraftPosition;
uniform vec3 CraftRight;
uniform vec3 CraftUp;
uniform vec3 CraftForward;
uniform float ShipScale;
uniform float WarpStretch;
uniform float Time;
uniform float WarpCharge;
uniform float WarpActive;
uniform vec3 Nozzle;
uniform float BayOpen;
uniform mat4 LocalTransform;
uniform int ObjectKind;

out vec3 vLocal;
out vec3 vWorld;
out vec3 vNormal;
out vec3 vModelNormal;
out vec2 vUv;
out vec4 vColor;
flat out vec4 vMaterial;

mat2 rotation(float a) {
    float c = cos(a), s = sin(a);
    return mat2(c, s, -s, c);
}

// Move the vertices in both the camera and reflective shadow passes. Keep
// vLocal in the bind pose so the ceramic grain moves with the mechanism.
void animateNacelle(inout vec3 p, inout vec3 n) {
    float cx = sign(p.x) * Nozzle.x;
    if (Material.z == 14.0) {
        vec2 hub = vec2(cx, .098);
        mat2 rotor = rotation(sign(cx) * (.71 * Time + 1.25 * WarpCharge));
        p.xy = hub + rotor * (p.xy - hub);
        n.xy = rotor * n.xy;
    } else if (Material.z >= 15.0) {
        // Piston ends are separated in height in the closed pose.
        if (Material.z == 17.0 && p.y < (p.z < -.42 ? .0815 : .092)) return;
        float flank = sign(p.x - cx);
        float deployment = .86 * smoothstep(.14, .91, WarpCharge) + .14 * WarpActive;
        vec3 hinge = vec3(cx + .005 * flank, .102, -.328);
        mat2 lift = rotation(.124 * deployment);
        mat2 split = rotation(.105 * deployment * flank);
        p -= hinge;
        p.yz = lift * p.yz;
        p.xz = split * p.xz;
        n.yz = lift * n.yz;
        n.xz = split * n.xz;
        p += hinge;
    }
}

void main() {
    vec3 localPosition = Position;
    vec3 movingNormal = Normal;
    if (ObjectKind == 0) {
        if (Material.z >= 14.0 && Material.z <= 17.0) animateNacelle(localPosition, movingNormal);
        if (Material.z == 8.0 || Material.z == 9.0) {
            // The stepped rail depth identifies each rigid panel, including its facing.
            float track = round((Position.z - (-.182 + .001504)) / .001222);
            float travel = .02030 - (.00225 + .00450 * track) * 1.10;
            localPosition.y += (Material.z == 8.0 ? travel : -travel) * BayOpen;
        }
    }
    vec3 local = (LocalTransform * vec4(localPosition, 1.0)).xyz * ShipScale;
    float stretch = ObjectKind == 2 ? 1.0 : max(WarpStretch, 1.0);
    local.z *= stretch;
    vec3 world = CraftPosition
        + CraftRight * local.x
        + CraftUp * local.y
        + CraftForward * local.z;
    vec3 localNormal = mat3(LocalTransform) * movingNormal;
    vec3 basisNormal = CraftRight * localNormal.x + CraftUp * localNormal.y
        + CraftForward * (localNormal.z / stretch);
    vModelNormal = Normal;
    // The optical stack is sampled in the rotating vane's current position.
    vLocal = Material.z == 14.0 ? localPosition : Position;
    vWorld = world;
    vNormal = normalize(basisNormal);
    vUv = UV;
    vColor = Color;
    vMaterial = Material;
    gl_Position = ViewProjection * vec4(world, 1.0);
}
