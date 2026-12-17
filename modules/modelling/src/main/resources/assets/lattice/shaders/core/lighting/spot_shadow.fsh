#version 150

uniform sampler2D Sampler0;
uniform sampler2D PreviousDepth;
uniform int ShadowLayer;
uniform int ksg_AlphaMode;

in vec4 vertexColor;
in vec2 texCoord0;
in vec2 textureUV;
flat in vec4 textureBounds;
flat in float alphaCutoff;
out vec4 fragColor;

void main() {
    vec2 uv = texCoord0;
    vec2 span = textureBounds.zw - textureBounds.xy;
    if (abs(span.x) > 0.000001 && abs(span.y) > 0.000001) {
        uv = textureBounds.xy + fract(textureUV) * span;
    }
    float alpha = texture(Sampler0, uv).a * vertexColor.a;
    if (ksg_AlphaMode == 1) alpha = step(alphaCutoff, alpha);
    if (alpha <= 0.0 || (ShadowLayer == 0) != (alpha >= 1.0)) discard;
    // Keep coincident faces (including the two sides of a thin panel) in a single layer.
    if (ShadowLayer == 2 && gl_FragCoord.z <= texelFetch(PreviousDepth, ivec2(gl_FragCoord.xy), 0).r + 0.00000012) discard;
    gl_FragDepth = gl_FragCoord.z;
    fragColor = vec4(1.0 / gl_FragCoord.w, alpha, 0.0, 1.0);
}
