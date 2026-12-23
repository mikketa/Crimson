#!/usr/bin/env bash
# Compares every item at rest with what the client's own models give in each place it can be shown in, and the atlas of their pictures.
# Called by parity.sh. Arguments: its working folder, with `crimson` and the compiled oracles, the class path, then the client jar.
set -euo pipefail
out="$1"
cp="$2"
jar="$3"
mkdir -p "$out/items"
(cd "$out/items" && "$MC_JAVA/bin/jar" xf "$jar" assets/minecraft/items assets/minecraft/models assets/minecraft/atlases assets/minecraft/textures/block \
    assets/minecraft/textures/item assets/minecraft/textures/trims assets/minecraft/textures/palettes assets/minecraft/textures/colormap \
    assets/minecraft/textures/entity/conduit assets/minecraft/textures/entity/bell assets/minecraft/textures/entity/enchantment)
"$out/crimson" parity-items "$out/items/assets" > "$out/items/blood.txt"
(cd "$out/items" && "$MC_JAVA/bin/java" -XX:TieredStopAtLevel=1 -XX:ActiveProcessorCount=2 -cp "$out:$cp" ItemsOracle "$jar" java.txt > java.log 2>&1) \
    || { grep -v WARN "$out/items/java.log" | tail -30; exit 1; }
if ! cmp -s "$out/items/java.txt" "$out/items/blood.txt"; then
    echo "the client draws items differently:"
    { diff "$out/items/java.txt" "$out/items/blood.txt" || true; } | head -12
    exit 1
fi
echo "items: $(wc -l < "$out/items/java.txt") values, identical to those of the client"
