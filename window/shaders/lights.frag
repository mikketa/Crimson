// The colors of the 16 levels of light from blocks, across, and of the 16 levels of light from the sky, down.
// Light from blocks loses its tint at both ends. The gamma brightens dark colors without changing their hue.
#version 450

layout(set = 3, binding = 0) uniform Lights { vec3 tint; float block_strength; vec3 sky; float sky_strength; vec3 ambient; float gamma; };

layout(location = 0) out vec4 painted;

float curve(float level) { return level / (4.0 - 3.0 * level); }

void main() {
    vec2 level = floor(gl_FragCoord.xy) / 15.0;
    float white = 0.9 * ((2.0 * level.x - 1.0) * (2.0 * level.x - 1.0));
    vec3 color = ambient + sky * (curve(level.y) * sky_strength);
    color = clamp(color + mix(tint, vec3(1.0), white) * (curve(level.x) * block_strength), 0.0, 1.0);
    float most = max(max(color.r, color.g), color.b);
    float rest = 1.0 - most;
    painted = vec4(mix(color, color * ((1.0 - rest * rest * rest * rest) / most), gamma), 1.0);
}
