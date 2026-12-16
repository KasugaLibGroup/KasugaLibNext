#version 150
in vec3 Position;
in vec2 UV0;
in vec4 Color;
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
out vec2 aperture;
out vec3 edgeColor;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    aperture = UV0 * 2.0 - 1.0;
    edgeColor = Color.rgb;
}
