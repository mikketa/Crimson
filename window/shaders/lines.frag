// The lines around the block in sight, hidden by the fog.
#version 450
#extension GL_GOOGLE_include_directive : require
#include "fog.glsl"

layout(location = 0) in vec2 range;
layout(location = 1) in vec4 tint;

layout(location = 0) out vec4 painted;

void main() { painted = fogged(tint, thickness(range.x, start, end), thickness(range.y, far_start, far_end)); }
