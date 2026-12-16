#version 150

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV2;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec2 localPosition;
out vec2 edgePosition;
out vec4 tint;
flat out ivec2 borders;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    localPosition = UV0;
    borders = UV2 / 4096;
    edgePosition = vec2(UV2 % 4096) / 1024.0 - 1.0;
    tint = Color;
}
