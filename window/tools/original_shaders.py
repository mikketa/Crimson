# Compiles the client's own shaders so that the window can use them instead of ours, to compare the pictures.
# Their code is untouched: only the declarations of their values are replaced, because SDL wants other numbers and Crimson groups them otherwise.
# Arguments: the client jar, the output folder, then the shader for the pictures of the sky (position_tex_color by default).
import re
import subprocess
import sys
import zipfile

FRAME = "layout(set = 1, binding = 0) uniform Frame { mat4 ProjMat; mat4 ModelViewMat; vec3 CameraOffset; };\n"
SECTION = "layout(set = 1, binding = 1) uniform Section { vec3 corner; float ChunkVisibility; };\n#define ChunkPosition ivec3(corner)\nconst ivec3 CameraBlockPos = ivec3(0);\n"
FOG = (
    "layout(set = 3, binding = 0) uniform Fog { vec4 FogColor; float FogEnvironmentalStart; float FogEnvironmentalEnd;"
    " float FogRenderDistanceStart; float FogRenderDistanceEnd; float FogSkyEnd; float FogCloudsEnd; };\n"
)
SIZE = "const int UseRgss = 0;\n#define TextureSize textureSize(Sampler0, 0)\n"

LIGHTS = (
    "layout(set = 3, binding = 0) uniform Lights { vec3 tint; float block_strength; vec3 sky; float sky_strength; vec3 ambient; float gamma; };\n"
    "struct Info { float SkyFactor; float BlockFactor; float NightVisionFactor; float DarknessScale; float BossOverlayWorldDarkeningFactor;"
    " float BrightnessFactor; vec3 BlockLightTint; vec3 SkyLightColor; vec3 AmbientColor; vec3 NightVisionColor; };\n"
    "#define lightmapInfo Info(sky_strength, block_strength, 0.0, 0.0, 0.0, gamma, tint, sky, ambient, vec3(0.0))\n"
    "#define texCoord (gl_FragCoord.xy / 16.0)\n"
)

CLOUDS = (
    "layout(set = 0, binding = 0) readonly buffer Faces { int faces[]; };\n"
    "layout(set = 1, binding = 1) uniform Clouds { vec4 CloudColor; vec3 CloudOffset; };\nconst vec3 CellSize = vec3(12.0, 4.0, 12.0);\n"
    "int face_byte(int at) { return bitfieldExtract(faces[at / 3], at % 3 * 8, 8); }\n"
)
PLACE = (
    "layout(set = 1, binding = 0) uniform Place { vec4 area; vec2 size; vec2 edge; };\n#define UPadding edge.x\n#define VPadding edge.y\n"
    "#define ProjectionMatrix mat4(2.0 / size.x, 0, 0, 0, 0, -2.0 / size.y, 0, 0, 0, 0, 1, 0, -1, 1, 0, 1)\n"
    "#define SpriteMatrix mat4(area.z, 0, 0, 0, 0, area.w, 0, 0, 0, 0, 1, 0, area.x, area.y, 0, 1)\n"
)
FRAMES = (
    "layout(set = 2, binding = 0) uniform sampler2D frames;\n"
    "layout(set = 3, binding = 0) uniform Frames { vec4 level_and_size; vec2 CurrentSprite; vec2 NextSprite; };\n#define MipMapLevel int(level_and_size.x)\n"
    "vec4 texel(vec2 corner, vec2 uv, int level) {"
    " return texelFetch(frames, ivec2(corner + clamp(floor(uv * level_and_size.zw), vec2(0.0), level_and_size.zw - 1.0)), level); }\n"
)

PROPS = (
    "layout(set = 1, binding = 1) uniform Section { vec3 corner; float lower; };\nlayout(location = 0) in vec3 position;\nlayout(location = 1) in vec4 bytes;\n"
    "layout(location = 2) in vec2 UV0;\nlayout(location = 3) in ivec2 UV2;\n#define Position (position + corner + CameraOffset)\n#define Color vec4(1.0)\n"
    "vec3 signed_bytes(vec3 v) { return (v - 256.0 * step(128.0, v)) / 127.0; }\n#define Normal signed_bytes(round(bytes.xyz * 255.0))\n"
    "#define Light0_Direction normalize(vec3(0.2, 1.0, -0.7))\n#define Light1_Direction normalize(vec3(-0.2, lower, 0.7))\n"
)
MOBS = PROPS.replace("#define Color vec4(1.0)\n", "layout(location = 4) in vec4 Color;\n")
ICONS = (
    MOBS.replace("vec3 corner; float lower; };", "vec3 corner; float unused; vec3 lamp; vec3 other; };")
    .replace("normalize(vec3(0.2, 1.0, -0.7))", "lamp")
    .replace("normalize(vec3(-0.2, lower, 0.7))", "other")
)
LINES = (
    "layout(set = 1, binding = 1) uniform Screen { vec2 ScreenSize; };\nlayout(location = 0) in vec3 Position;\nlayout(location = 1) in vec2 axis_and_width;\n"
    "layout(location = 2) in vec4 Color;\n#define Normal vec3(equal(ivec3(axis_and_width.x), ivec3(0, 1, 2)))\n#define LineWidth axis_and_width.y\n"
)
CRACKS = "layout(location = 0) in vec3 Position;\nlayout(location = 1) in vec2 UV0;\nlayout(location = 2) in vec4 Color;\n"


def paint(binding):
    return f"layout(set = 3, binding = {binding}) uniform Paint {{ vec4 ColorModulator; }};\n"


def resolve(jar, path):
    def include(match):
        return resolve(jar, f"include/{match.group(1)}")

    text = jar.read(f"assets/minecraft/shaders/{path}").decode()
    return re.sub(r"#include <minecraft:([^>]+)>", include, text)


def build(jar, path, values, out, defines=()):
    stage = "vert" if path.endswith(".vsh") else "frag"
    text = resolve(jar, f"core/{path}")
    text = re.sub(r"#version \d+\n", "", text)
    text = re.sub(r"layout\(std140\) uniform \w+ \{.*?\}[^;]*;", "", text, flags=re.S)
    text = re.sub(r"texelFetch\(CloudFaces, ([^)]+)\)\.r", r"face_byte(\1)", text).replace("uniform isamplerBuffer CloudFaces;", "")
    if values == FRAMES:
        text = re.sub(r"uniform sampler2D \w+;", "", text).replace("textureLod(", "texel(")
    if path == "item.vsh":
        text = text.replace("uniform sampler2D Sampler1;", "").replace("texelFetch(Sampler1, UV1, 0)", "vec4(1.0)")
    if PROPS in values or MOBS in values or ICONS in values or LINES in values or CRACKS in values:
        text = re.sub(r"layout\(location = \d\) in \w+ \w+;", "", text)
    samplers = 0 if stage == "vert" else 2
    text = re.sub(r"uniform sampler2D", f"layout(set = {samplers}, binding = 0) uniform sampler2D", text)
    text = re.sub(r"layout\(location = 0\) in vec2 texCoord;", "", text) if values == LIGHTS else text
    text = f"#version 450\n{values}{text}"
    command = ["glslc", "-O", f"-fshader-stage={stage}", *(f"-D{d}" for d in defines), "-", "-o", f"{out}.{stage}.spv"]
    subprocess.run(command, input=text.encode(), check=True)


jar_path, folder = sys.argv[1:3]
picture = sys.argv[3] if len(sys.argv) > 3 else "position_tex_color"
with zipfile.ZipFile(jar_path) as client:
    build(client, "lightmap.fsh", LIGHTS, f"{folder}/lights")
    build(client, "terrain.vsh", FRAME + SECTION, f"{folder}/terrain")
    build(client, "terrain.fsh", FOG + SIZE, f"{folder}/solid")
    build(client, "terrain.fsh", FOG + SIZE, f"{folder}/cutout", ["ALPHA_CUTOUT=0.5"])
    build(client, "terrain.fsh", FOG + SIZE, f"{folder}/translucent", ["ALPHA_CUTOUT=0.1"])
    build(client, "sky.vsh", FRAME, f"{folder}/sky")
    build(client, "sky.fsh", FOG + paint(1), f"{folder}/sky")
    build(client, f"{picture}.vsh", FRAME, f"{folder}/picture")
    build(client, f"{picture}.fsh", paint(0), f"{folder}/picture")
    build(client, "clouds.vsh", FRAME + CLOUDS, f"{folder}/clouds")
    build(client, "clouds.fsh", FOG, f"{folder}/clouds")
    build(client, "animate_sprite.vsh", PLACE, f"{folder}/moving")
    build(client, "animate_sprite_interpolate.fsh", FRAMES, f"{folder}/moving")
    build(client, "entity.vsh", FRAME + PROPS, f"{folder}/props", ["NO_OVERLAY"])
    build(client, "entity.fsh", FOG + "const vec4 ColorModulator = vec4(1.0);\n", f"{folder}/props", ["NO_OVERLAY", "ALPHA_CUTOUT=0.1"])
    plain = FOG + "const vec4 ColorModulator = vec4(1.0);\n"
    for name, defines in [("mobs", ["PER_FACE_LIGHTING"]), ("culled", [])]:
        build(client, "entity.vsh", FRAME + MOBS, f"{folder}/{name}", ["NO_OVERLAY", *defines])
        build(client, "entity.fsh", plain, f"{folder}/{name}", ["NO_OVERLAY", "ALPHA_CUTOUT=0.1", *defines])
    for name, values in [("items", MOBS), ("icons", ICONS)]:
        build(client, "item.vsh", FRAME + values, f"{folder}/{name}")
        build(client, "item.fsh", plain, f"{folder}/{name}", ["ALPHA_CUTOUT=0.1"])
    build(client, "rendertype_lines.vsh", FRAME + LINES, f"{folder}/lines")
    build(client, "rendertype_lines.fsh", plain, f"{folder}/lines")
    build(client, "rendertype_crumbling.vsh", FRAME + CRACKS, f"{folder}/cracks")
    build(client, "rendertype_crumbling.fsh", plain, f"{folder}/cracks")
    build(client, "rendertype_entity_shadow.vsh", FRAME + MOBS, f"{folder}/shadow")
    build(client, "rendertype_entity_shadow.fsh", plain, f"{folder}/shadow")
