#version 150

#moj_import <light.glsl>
#moj_import <fog.glsl>
#moj_import <lattice:ksg_lighting.glsl>

in vec3 Position;
in vec4 Color;
in vec3 Normal;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec4 Tangent;
in int BoneBindingType;
in vec4 BoneIndices;
in vec4 BoneWeights;
in vec3 sdefR0;
in vec3 sdefR1;
in vec3 sdefC;
in vec2 TextureUV;
in vec4 TextureBounds;
in float AlphaCutoff;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform int FogShape;
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;
uniform samplerBuffer ksg_InstanceData;
uniform samplerBuffer ksg_BoneTransforms;
uniform int ksg_Instanced;
uniform int ksg_LightingMode;
uniform vec4 ksg_BlockShade;
uniform vec3 Light0_Direction;
uniform vec3 Light1_Direction;

out float vertexDistance;
out vec4 vertexColor;
out vec4 lightMapColor;
out vec4 overlayColor;
out vec2 texCoord0;
out vec2 textureUV;
flat out vec4 textureBounds;
flat out float alphaCutoff;
out vec3 viewPos;
out vec3 viewNormal;
out mat3 TBN;
out vec3 viewLight0_Direction;
out vec3 viewLight1_Direction;

int ksg_BatchBoneOffset = 0;
#define KSG_BONE_INDEX_OFFSET ksg_BatchBoneOffset
#moj_import <lattice:ksg_skinning.transform.glsl>

const int KSG_OBJECT_TEXELS = 9;

void main() {
    int objectIndex = ksg_Instanced != 0 ? gl_InstanceID : UV1.x;
    int objectBase = objectIndex * KSG_OBJECT_TEXELS;
    mat4 modelPose = mat4(
        texelFetch(ksg_InstanceData, objectBase),
        texelFetch(ksg_InstanceData, objectBase + 1),
        texelFetch(ksg_InstanceData, objectBase + 2),
        texelFetch(ksg_InstanceData, objectBase + 3)
    );
    mat3 modelNormal = mat3(
        texelFetch(ksg_InstanceData, objectBase + 4).xyz,
        texelFetch(ksg_InstanceData, objectBase + 5).xyz,
        texelFetch(ksg_InstanceData, objectBase + 6).xyz
    );
    vec4 parameters = texelFetch(ksg_InstanceData, objectBase + 7);
    vec4 packedLighting = texelFetch(ksg_InstanceData, objectBase + 8);
    ksg_BatchBoneOffset = int(parameters.y);

    vec3 skinnedPosition = Position;
    vec3 skinnedNormal = Normal;
    vec4 skinnedTangent = Tangent;
    if (parameters.z > 0.5) {
        ksg_applyGpuSkinning(skinnedPosition, skinnedNormal, skinnedTangent);
    }

    vec4 posWorld = modelPose * vec4(skinnedPosition, 1.0);
    vertexColor = vec4(Color.rgb, Color.a);
    if (ksg_LightingMode != 0) {
        vec3 worldNormal = normalize(modelNormal * skinnedNormal);
        if (!(length(worldNormal) > 0.000001)) worldNormal = vec3(0.0, 1.0, 0.0);
        vertexColor = ksg_LightingMode == 1
                ? vec4(Color.rgb * ksg_block_shade(worldNormal, ksg_BlockShade), Color.a)
                : minecraft_mix_light(Light0_Direction, Light1_Direction, worldNormal, Color);
    }
    // LightTexture.pack stores 0..15 block/sky levels as packed 16-bit
    // components (0, 16, ... 240), while the light texture is 16x16.
    lightMapColor = texelFetch(Sampler2, ivec2(packedLighting.xy) / 16, 0);
    overlayColor = texelFetch(Sampler1, ivec2(packedLighting.zw), 0);
    texCoord0 = UV0;
    textureUV = TextureUV;
    textureBounds = TextureBounds;
    alphaCutoff = AlphaCutoff;

    vec4 viewPos4 = ModelViewMat * posWorld;
    viewPos = viewPos4.xyz;
    vertexDistance = fog_distance(viewPos, FogShape);
    mat3 normalMatrix = mat3(ModelViewMat) * modelNormal;
    viewNormal = normalize(normalMatrix * skinnedNormal);
    if (!(length(viewNormal) > 1e-6)) viewNormal = vec3(0.0, 1.0, 0.0);

    vec3 tangent = ksg_orthogonalTangent(viewNormal, mat3(ModelViewMat) * (mat3(modelPose) * skinnedTangent.xyz));
    vec3 bitangent = cross(viewNormal, tangent) * skinnedTangent.w;
    TBN = mat3(tangent, bitangent, viewNormal);

    mat3 viewRotation = mat3(ModelViewMat);
    viewLight0_Direction = normalize(viewRotation * Light0_Direction);
    viewLight1_Direction = normalize(viewRotation * Light1_Direction);
    // Zero/NaN light directions (uniforms left at defaults in manual draw paths) would poison
    // NdotH/specular — fall back to a valid direction.
    if (!(length(viewLight0_Direction) > 1e-6)) viewLight0_Direction = vec3(0.0, 1.0, 0.0);
    if (!(length(viewLight1_Direction) > 1e-6)) viewLight1_Direction = vec3(0.0, 1.0, 0.0);
    gl_Position = ProjMat * viewPos4;
}
