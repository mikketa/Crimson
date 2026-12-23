// Chests and bells: like the terrain, but two lamps far above shade them from their normal, whose three signed bytes come as a color.
// `lower` is 1, or -1 in the Nether, where the second lamp shines from below.
#version 450

layout(set = 1, binding = 0) uniform Frame { mat4 projection; mat4 view; vec3 camera; };
layout(set = 1, binding = 1) uniform Section { vec3 corner; float lower; };
layout(set = 0, binding = 0) uniform sampler2D lights;

layout(location = 0) in vec3 position;
layout(location = 1) in vec4 bytes;
layout(location = 2) in vec2 texel;
layout(location = 3) in ivec2 light;

layout(location = 0) out vec4 shade;
layout(location = 1) out vec2 uv;
layout(location = 2) out vec2 range;
layout(location = 3) out vec4 lit;

void main() {
    vec3 at = position + corner + camera;
    gl_Position = projection * view * vec4(at, 1.0);
    vec3 whole = round(bytes.xyz * 255.0);
    vec3 normal = (whole - 256.0 * step(128.0, whole)) / 127.0;
    vec2 lamps = max(vec2(0.0), vec2(dot(normalize(vec3(0.2, 1.0, -0.7)), normal), dot(normalize(vec3(-0.2, lower, 0.7)), normal)));
    shade = vec4(vec3(min(1.0, (lamps.x + lamps.y) * 0.6 + 0.4)), 1.0);
    lit = texture(lights, clamp(light / 256.0 + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));
    uv = texel;
    range = vec2(length(at), max(length(at.xz), abs(at.y)));
}
