#!/usr/bin/env bash
# Compares the entities that generation places: what the client's own renderers draw for each kind, age, color and equipment, and the shadows below.
# Called by parity.sh. Arguments: its working folder, with `crimson` and the compiled oracles, the class path, then the client jar.
set -euo pipefail
out="$1"
cp="$2"
jar="$3"
mkdir -p "$out/mobs"
(cd "$out/mobs" && "$MC_JAVA/bin/jar" xf "$jar" assets/minecraft/textures/entity)
"$out/crimson" parity-mobs "$out/mobs/assets" "$out/mobs/entities.nbt" > "$out/mobs/blood.txt"
(cd "$out/mobs" && "$MC_JAVA/bin/java" -XX:TieredStopAtLevel=1 -XX:ActiveProcessorCount=2 -cp "$out:$cp" MobsOracle "$jar" entities.nbt java.txt > java.log 2>&1) \
    || { grep -v WARN "$out/mobs/java.log" | tail -30; exit 1; }
if ! cmp -s "$out/mobs/java.txt" "$out/mobs/blood.txt"; then
    echo "the client draws entities differently:"
    { diff "$out/mobs/java.txt" "$out/mobs/blood.txt" || true; } | head -12
    exit 1
fi
echo "mobs: $(grep -vc '^ ' "$out/mobs/java.txt") entities, $(grep -c '^ ' "$out/mobs/java.txt") pieces, $(awk '/^ / && $1 != "holds" {n+=$(NF-1)} END{print n}' "$out/mobs/java.txt") vertices, identical to those of the client"
