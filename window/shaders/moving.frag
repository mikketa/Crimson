// A mix of two frames, whose corners are `from` and `to` in the texture that holds them all.
#version 450

layout(set = 2, binding = 0) uniform sampler2D frames;
layout(set = 3, binding = 0) uniform Frames { vec4 level_and_size; vec2 from; vec2 to; };

layout(location = 0) in float share;
layout(location = 1) in vec2 uv;

layout(location = 0) out vec4 painted;

vec4 texel(vec2 corner) {
    vec2 size = level_and_size.zw;
    return texelFetch(frames, ivec2(corner + clamp(floor(uv * size), vec2(0.0), size - 1.0)), int(level_and_size.x));
}

void main() { painted = mix(texel(from), texel(to), share); }
