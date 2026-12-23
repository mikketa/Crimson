// Terrain: where a vertex goes, how light colors it, and how far it is for the fog.
// The position is added up from the section, then from the camera, in this order, to lose as little precision as the game.
// `shown` fades new sections in, except close to the camera.
#version 450

layout(set = 1, binding = 0) uniform Frame { mat4 projection; mat4 view; vec3 camera; };
layout(set = 1, binding = 1) uniform Section { vec3 corner; float shown; };
layout(set = 0, binding = 0) uniform sampler2D lights;

layout(location = 0) in vec3 position;
layout(location = 1) in vec4 color;
layout(location = 2) in vec2 texel;
layout(location = 3) in ivec2 light;

layout(location = 0) out vec4 tint;
layout(location = 1) out vec2 uv;
layout(location = 2) out vec3 range;

void main() {
    vec3 at = position + corner + camera;
    gl_Position = projection * view * vec4(at, 1.0);
    float far = length(at);
    tint = color * texture(lights, clamp(light / 256.0 + 0.5 / 16.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0)));
    uv = texel;
    range = vec3(far, max(length(at.xz), abs(at.y)), mix(1.0, shown, clamp((far - 16.0) / 16.0, 0.0, 1.0)));
}
