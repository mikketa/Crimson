// The shadow under an entity: where it lies, how dark it is, and how far for the fog.
#version 450

layout(set = 1, binding = 0) uniform Frame { mat4 projection; mat4 view; vec3 camera; };
layout(set = 1, binding = 1) uniform Chunk { vec3 corner; float lower; };

layout(location = 0) in vec3 position;
layout(location = 2) in vec2 texel;
layout(location = 4) in vec4 color;

layout(location = 0) out vec2 range;
layout(location = 1) out vec4 tint;
layout(location = 2) out vec2 uv;

void main() {
    vec3 at = position + corner + camera;
    gl_Position = projection * view * vec4(at, 1.0);
    range = vec2(length(at), max(length(at.xz), abs(at.y)));
    tint = color;
    uv = texel;
}
