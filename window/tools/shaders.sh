#!/usr/bin/env bash
# Compiles the shaders to the SPIR-V files that the window reads. Argument: the output folder. Needs glslc.
set -euo pipefail
from="$(cd "$(dirname "$0")/../shaders" && pwd)"
mkdir -p "$1"
for shader in lights.vert lights.frag terrain.vert sky.vert sky.frag picture.vert picture.frag clouds.vert clouds.frag moving.vert moving.frag props.vert props.frag mobs.vert mobs.frag shadow.vert shadow.frag lines.vert lines.frag cracks.vert cracks.frag; do glslc -O "$from/$shader" -o "$1/$shader.spv"; done
glslc -O "$from/terrain.frag" -o "$1/solid.frag.spv"
glslc -O -DCUTOFF=0.5 "$from/terrain.frag" -o "$1/cutout.frag.spv"
glslc -O -DCUTOFF=0.1 "$from/terrain.frag" -o "$1/translucent.frag.spv"
glslc -O -DICONS "$from/mobs.vert" -o "$1/icons.vert.spv"
for name in culled items; do for stage in vert frag; do cp "$1/mobs.$stage.spv" "$1/$name.$stage.spv"; done; done
cp "$1/mobs.frag.spv" "$1/icons.frag.spv"
