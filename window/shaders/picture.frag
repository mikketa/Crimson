// Everything without light nor fog. Shapes without a picture use a white one.
#version 450

layout(set = 2, binding = 0) uniform sampler2D picture;
layout(set = 3, binding = 0) uniform Paint { vec4 paint; };

layout(location = 0) in vec2 uv;
layout(location = 1) in vec4 tint;

layout(location = 0) out vec4 painted;

void main() {
    vec4 color = texture(picture, uv) * tint;
    if (color.a == 0.0) { discard; }
    painted = color * paint;
}
