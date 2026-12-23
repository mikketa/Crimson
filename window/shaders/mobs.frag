// Animals and creatures: their texture, shaded for the face that is seen, then lit, then hidden by the fog.
#version 450
#extension GL_GOOGLE_include_directive : require
#include "fog.glsl"

layout(set = 2, binding = 0) uniform sampler2D sheet;

layout(location = 0) in vec2 range;
layout(location = 1) in vec4 back;
layout(location = 2) in vec4 front;
layout(location = 3) in vec4 lit;
layout(location = 4) in vec2 uv;

layout(location = 0) out vec4 painted;

void main() {
    vec4 color = texture(sheet, uv);
    if (color.a < 0.1) { discard; }
    painted = fogged(color * (gl_FrontFacing ? front : back) * lit, thickness(range.x, start, end), thickness(range.y, far_start, far_end));
}
