// The lines around the block in sight: each corner moves sideways on the screen by the width of the line, a little nearer than the block.
#version 450

layout(set = 1, binding = 0) uniform Frame { mat4 projection; mat4 view; };
layout(set = 1, binding = 1) uniform Screen { vec2 size; };

layout(location = 0) in vec3 position;
layout(location = 1) in vec2 axis_and_width;
layout(location = 2) in vec4 color;

layout(location = 0) out vec2 range;
layout(location = 1) out vec4 tint;

const float NEARER = 1.0 - 1.0 / 256.0;

void main() {
    mat4 place = projection * mat4(NEARER, 0, 0, 0, 0, NEARER, 0, 0, 0, 0, NEARER, 0, 0, 0, 0, 1) * view;
    vec4 here = place * vec4(position, 1.0);
    vec4 there = place * vec4(position + vec3(equal(ivec3(axis_and_width.x), ivec3(0, 1, 2))), 1.0);
    vec3 from = here.xyz / here.w;
    vec2 along = normalize((there.xy / there.w - from.xy) * size);
    vec2 aside = vec2(-along.y, along.x) * axis_and_width.y / size;
    if (aside.x < 0.0) { aside = -aside; }
    gl_Position = vec4((from + vec3(gl_VertexIndex % 2 == 0 ? aside : -aside, 0.0)) * here.w, here.w);
    range = vec2(length(position), max(length(position.xz), abs(position.y)));
    tint = color;
}
