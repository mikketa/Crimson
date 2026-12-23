// Clouds: one color, which fades away with the distance.
#version 450
#extension GL_GOOGLE_include_directive : require
#include "fog.glsl"

layout(location = 0) in float range;
layout(location = 1) in vec4 tint;

layout(location = 0) out vec4 painted;

void main() { painted = vec4(tint.rgb, tint.a * (1.0 - thickness(range, 0.0, clouds_end))); }
