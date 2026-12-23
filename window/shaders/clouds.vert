// Clouds: four corners for each word of `faces`, whose bits minecraft.clouds explains. The top is the brightest side, the bottom the darkest.
#version 450

layout(set = 0, binding = 0) readonly buffer Faces { int faces[]; };
layout(set = 1, binding = 0) uniform Frame { mat4 projection; mat4 view; };
layout(set = 1, binding = 1) uniform Clouds { vec4 color; vec3 corner; };

layout(location = 0) out float range;
layout(location = 1) out vec4 tint;

const vec3 CELL = vec3(12.0, 4.0, 12.0);
const float BRIGHTNESS[6] = float[](0.7, 1.0, 0.8, 0.8, 0.9, 0.9);
const ivec3 CORNERS = ivec3(0xF03CC3, 0x6666F0, 0xC3F066);

void main() {
    int face = faces[gl_VertexIndex / 4];
    int side = face >> 16 & 7;
    int turn = gl_VertexIndex % 4;
    if ((face >> 20 & 1) == 1) { turn = 3 - turn; }
    ivec2 cell = ivec2(bitfieldExtract(face, 0, 8) << 1 | (face >> 23 & 1), bitfieldExtract(face, 8, 8) << 1 | (face >> 22 & 1));
    vec3 at = vec3(CORNERS >> side * 4 + turn & 1) * CELL + vec3(cell.x, 0.0, cell.y) * CELL + corner;
    gl_Position = projection * view * vec4(at, 1.0);
    range = length(at);
    tint = vec4(vec3(BRIGHTNESS[side]), 1.0) * color;
}
