// Animals and creatures: two lamps far above shade both faces of a quad from its normal, whose three signed bytes come as a color, then the light map colors them.
// `lower` is 1, or -1 in the Nether, where the second lamp shines from below. With ICONS, for the items of the bar, the lamps are those of the interface.
#version 450

layout(set = 1, binding = 0) uniform Frame { mat4 projection; mat4 view; vec3 camera; };
#ifdef ICONS
layout(set = 1, binding = 1) uniform Icons { vec3 corner; float unused; vec3 lamp; vec3 other; };
#define LAMP lamp
#define OTHER other
#else
layout(set = 1, binding = 1) uniform Chunk { vec3 corner; float lower; };
#define LAMP normalize(vec3(0.2, 1.0, -0.7))
#define OTHER normalize(vec3(-0.2, lower, 0.7))
#endif
layout(set = 0, binding = 0) uniform sampler2D lights;

layout(location = 0) in vec3 position;
layout(location = 1) in vec4 bytes;
layout(location = 2) in vec2 texel;
layout(location = 3) in ivec2 light;
layout(location = 4) in vec4 color;

layout(location = 0) out vec2 range;
layout(location = 1) out vec4 back;
layout(location = 2) out vec4 front;
layout(location = 3) out vec4 lit;
layout(location = 4) out vec2 uv;

vec4 shaded(vec2 lamps) {
    vec2 seen = max(vec2(0.0), lamps);
    return vec4(color.rgb * min(1.0, (seen.x + seen.y) * 0.6 + 0.4), color.a);
}

void main() {
    vec3 at = position + corner + camera;
    gl_Position = projection * view * vec4(at, 1.0);
    vec3 whole = round(bytes.xyz * 255.0);
    vec3 normal = (whole - 256.0 * step(128.0, whole)) / 127.0;
    vec2 lamps = vec2(dot(LAMP, normal), dot(OTHER, normal));
    back = shaded(-lamps);
    front = shaded(lamps);
    lit = texture(lights, clamp(light / 256.0 + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));
    uv = texel;
    range = vec2(length(at), max(length(at.xz), abs(at.y)));
}
