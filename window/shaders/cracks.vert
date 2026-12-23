// The cracks of a block being broken: where they lie, and how far for the fog.
#version 450

layout(set = 1, binding = 0) uniform Frame { mat4 projection; mat4 view; };

layout(location = 0) in vec3 position;
layout(location = 1) in vec2 texel;
layout(location = 2) in vec4 color;

layout(location = 0) out vec2 range;
layout(location = 1) out vec4 tint;
layout(location = 2) out vec2 uv;

void main() {
    gl_Position = projection * view * vec4(position, 1.0);
    range = vec2(length(position), max(length(position.xz), abs(position.y)));
    tint = color;
    uv = texel;
}
