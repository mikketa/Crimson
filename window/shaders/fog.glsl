// The fog, shared by the terrain and the sky: the thickest of a round one, around the camera, and of one that stands at the edge of the world.

layout(set = 3, binding = 0) uniform Fog { vec4 haze; float start; float end; float far_start; float far_end; float sky_end; float clouds_end; };

float thickness(float far, float from, float to) {
    if (far <= from) { return 0.0; }
    return far >= to ? 1.0 : (far - from) / (to - from);
}

vec4 fogged(vec4 color, float near_fog, float edge_fog) {
    return vec4(mix(color.rgb, haze.rgb, max(near_fog, edge_fog) * haze.a), color.a);
}
