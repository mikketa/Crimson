// Terrain: the texture, sharp when seen from close and smooth on the edges of its texels, then the light, the fade of new sections and the fog.
// CUTOFF is the lowest alpha drawn, for the layers that have holes. The test comes after the fade, as in the game.
#version 450
#extension GL_GOOGLE_include_directive : require
#include "fog.glsl"

layout(set = 2, binding = 0) uniform sampler2D blocks;

layout(location = 0) in vec4 tint;
layout(location = 1) in vec2 uv;
layout(location = 2) in vec3 range;

layout(location = 0) out vec4 painted;

vec4 sharp(vec2 at) {
    vec2 size = 1.0 / vec2(textureSize(blocks, 0));
    vec2 across = dFdx(at);
    vec2 down = dFdy(at);
    vec2 spread = sqrt(across * across + down * down);
    vec2 texels = at / size;
    vec2 middle = round(texels) - 0.5;
    vec2 inside = clamp((texels - middle - 0.5) * size / spread + 0.5, 0.0, 1.0);
    return textureGrad(blocks, (middle + inside) * size, across, down);
}

void main() {
    vec4 color = sharp(uv) * tint;
    color = mix(haze * vec4(1.0, 1.0, 1.0, color.a), color, range.z);
#ifdef CUTOFF
    if (color.a < CUTOFF) { discard; }
#endif
    painted = fogged(color, thickness(range.x, start, end), thickness(range.y, far_start, far_end));
}
