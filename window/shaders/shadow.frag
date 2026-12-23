// The shadow under an entity. A square can reach past the round picture, which goes on with its edge.
#version 450
#extension GL_GOOGLE_include_directive : require
#include "fog.glsl"

layout(set = 2, binding = 0) uniform sampler2D sheet;

layout(location = 0) in vec2 range;
layout(location = 1) in vec4 tint;
layout(location = 2) in vec2 uv;

layout(location = 0) out vec4 painted;

void main() {
    vec4 color = texture(sheet, clamp(uv, 0.0, 1.0)) * tint;
    painted = fogged(color, thickness(range.x, start, end), thickness(range.y, far_start, far_end));
}
