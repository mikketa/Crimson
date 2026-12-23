#!/usr/bin/env bash
# Compares what the player sees: the camera, the mouse, the fog, the sky, the light and which sections are drawn, computed by the client's own classes.
# Called by parity.sh. Arguments: its working folder, with `crimson`, the compiled oracles and the data, the class path, then the client jar.
set -euo pipefail
out="$1"
cp="$2"
jar="$3"
(cd "$out" && "$MC_JAVA/bin/jar" xf "$jar" data/minecraft/timeline data/minecraft/tags/timeline)
mapfile -t biomes < <(find "$out/data/minecraft/worldgen/biome" -name '*.json' -printf '%f\n' | sed 's/\.json$//' | LC_ALL=C sort)
"$out/crimson" parity-view "$out/data" "${biomes[@]}" > "$out/view_blood.txt"
(cd "$out" && "$MC_JAVA/bin/java" -XX:TieredStopAtLevel=1 -XX:ActiveProcessorCount=2 -cp "$out:$cp" ViewOracle "$jar" view_java.txt > view.log 2>&1) \
    || { grep -v WARN "$out/view.log" | tail -30; exit 1; }
if ! cmp -s "$out/view_java.txt" "$out/view_blood.txt"; then
    echo "the client shows something else:"
    { diff "$out/view_java.txt" "$out/view_blood.txt" || true; } | head -12
    exit 1
fi
echo "view: $(wc -l < "$out/view_java.txt") values of the camera, the sky and the sections drawn, identical to those of the client"
