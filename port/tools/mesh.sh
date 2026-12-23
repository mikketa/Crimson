#!/usr/bin/env bash
# Compares what is sent to the GPU: the block atlas, the models of every state and the vertices of sections, built by the client's own classes.
# Called by parity.sh. Arguments: its working folder, with `crimson`, the compiled oracles and the data, the class path, then the client jar.
#   MESH_SECTIONS, MESH_SEEDS  a wider comparison: how many made-up sections, and the worlds that give the others
set -euo pipefail
out="$1"
cp="$2"
jar="$3"
(cd "$out" && "$MC_JAVA/bin/jar" xf "$jar" assets/minecraft/blockstates assets/minecraft/models assets/minecraft/atlases assets/minecraft/textures/block \
    assets/minecraft/textures/colormap assets/minecraft/textures/entity/conduit assets/minecraft/textures/entity/bell assets/minecraft/textures/entity/enchantment)
"$out/crimson" parity-mesh "$out/assets" "$out/data" "$out/sections" "${MESH_SECTIONS:-24}" ${MESH_SEEDS:-42} > "$out/mesh_blood.txt"
(cd "$out" && "$MC_JAVA/bin/java" -XX:TieredStopAtLevel=1 -XX:ActiveProcessorCount=2 -cp "$out:$cp" MeshOracle "$jar" mesh_java.txt sections > mesh.log 2>&1) \
    || { grep -v WARN "$out/mesh.log" | tail -30; exit 1; }
if ! cmp -s "$out/mesh_java.txt" "$out/mesh_blood.txt"; then
    echo "the client builds other textures, models or vertices:"
    { diff "$out/mesh_java.txt" "$out/mesh_blood.txt" || true; } | head -12
    exit 1
fi
echo "mesh: $(wc -l < "$out/mesh_java.txt") values over $(awk '/^vertices/{n+=$2} END{print n}' "$out/mesh_java.txt") vertices, identical to those of the client"
