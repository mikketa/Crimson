// A moving sprite over its place in the atlas, with its edge. The number of the first corner carries how far the next frame is, in thousandths.
#version 450

layout(set = 1, binding = 0) uniform Place { vec4 area; vec2 size; vec2 edge; };

layout(location = 0) out float share;
layout(location = 1) out vec2 uv;

const vec2 CORNERS[6] = vec2[](vec2(0, 0), vec2(1, 0), vec2(0, 1), vec2(0, 1), vec2(1, 0), vec2(1, 1));

void main() {
    vec2 corner = CORNERS[gl_VertexIndex & 7];
    vec2 at = (area.xy + corner * area.zw) / size * 2.0 - 1.0;
    gl_Position = vec4(at.x, -at.y, 0.0, 1.0);
    uv = corner + edge * (corner * 2.0 - 1.0);
    share = (gl_VertexIndex >> 3) / 1000.0;
}
