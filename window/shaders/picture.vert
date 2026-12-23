// Everything without light nor fog: the sun, the moon, the stars, the sunrise, the sky of the End and the text.
#version 450

layout(set = 1, binding = 0) uniform Frame { mat4 projection; mat4 view; };

layout(location = 0) in vec3 position;
layout(location = 1) in vec2 texel;
layout(location = 2) in vec4 color;

layout(location = 0) out vec2 uv;
layout(location = 1) out vec4 tint;

void main() {
    gl_Position = projection * view * vec4(position, 1.0);
    uv = texel;
    tint = color;
}
