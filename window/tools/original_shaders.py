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
    " float FogRenderDistanceStart; float FogRenderDistanceEnd; float FogSkyEnd; };\n"
)
SIZE = "const int UseRgss = 0;\n#define TextureSize textureSize(Sampler0, 0)\n"

LIGHTS = (
    "layout(set = 3, binding = 0) uniform Lights { vec3 tint; float block_strength; vec3 sky; float sky_strength; vec3 ambient; float gamma; };\n"
    "struct Info { float SkyFactor; float BlockFactor; float NightVisionFactor; float DarknessScale; float BossOverlayWorldDarkeningFactor;"
    " float BrightnessFactor; vec3 BlockLightTint; vec3 SkyLightColor; vec3 AmbientColor; vec3 NightVisionColor; };\n"
    "#define lightmapInfo Info(sky_strength, block_strength, 0.0, 0.0, 0.0, gamma, tint, sky, ambient, vec3(0.0))\n"
    "#define texCoord (gl_FragCoord.xy / 16.0)\n"
)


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
