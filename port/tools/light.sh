#!/usr/bin/env bash
# Compares light on generated terrain: a server without network, with features disabled, lights worlds saved by `crimson world --bare`.
# Called by parity.sh. Arguments: its working folder, with `crimson`, the compiled oracles and the data, then the class path.
#   LIGHT_RADIUS, LIGHT_SEEDS  a wider comparison
set -euo pipefail
out="$1"
cp="$2"
radius="${LIGHT_RADIUS:-5}"
worlds=()
mkdir -p "$out/lit"
: > "$out/light_blood.txt"
for seed in ${LIGHT_SEEDS:-42 -7 123456789}; do
    "$out/crimson" world "$out/data" "$seed" "$out/lit/world$seed" "$radius" --bare > /dev/null
    "$out/crimson" parity-light "$out/data" "$seed" "$radius" >> "$out/light_blood.txt"
    worlds+=("lit/world$seed")
done
(cd "$out" && "$MC_JAVA/bin/java" -DMC_DEBUG_ENABLED -DMC_DEBUG_DISABLE_FEATURES -cp "$out:$cp" LightOracle "$radius" light_java.txt "${worlds[@]}" > light.log 2>&1) \
    || { grep -v WARNING "$out/light.log" | tail -30; exit 1; }
if ! cmp -s "$out/light_java.txt" "$out/light_blood.txt"; then
    echo "a real server lights the generated terrain differently:"
    { diff "$out/light_java.txt" "$out/light_blood.txt" || true; } | head -12
    exit 1
fi
echo "light: $(wc -l < "$out/light_java.txt") values in ${#worlds[@]} worlds, identical to those of a real server"
