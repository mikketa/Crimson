// The two discs of the sky: one color that the fog hides near the horizon.
#version 450
#extension GL_GOOGLE_include_directive : require
#include "fog.glsl"

layout(set = 3, binding = 1) uniform Paint { vec4 paint; };

layout(location = 0) in vec2 range;

layout(location = 0) out vec4 painted;

void main() {
    painted = fogged(paint, thickness(range.x, 0.0, sky_end), thickness(range.y, sky_end, sky_end));
}
