#version 150

in vec3 iris_Position;
in vec3 iris_Normal;
in vec4 at_tangent;

out vec3 seenPosition;
out vec3 seenNormal;
out vec4 seenTangent;

void main() {
    seenPosition = iris_Position;
    seenNormal = iris_Normal;
    seenTangent = at_tangent;
    gl_Position = vec4(iris_Position, 1.0);
}
