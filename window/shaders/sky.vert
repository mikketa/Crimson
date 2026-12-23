// The two discs of the sky, which only the fog changes.
#version 450

layout(set = 1, binding = 0) uniform Frame { mat4 projection; mat4 view; };

layout(location = 0) in vec3 position;

layout(location = 0) out vec2 range;

void main() {
    gl_Position = projection * view * vec4(position, 1.0);
    range = vec2(length(position), max(length(position.xz), abs(position.y)));
}
