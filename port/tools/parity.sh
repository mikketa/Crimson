#!/usr/bin/env bash
# Compares the Blood port with Minecraft's own classes, bit for bit.
#   MC_JAR   Minecraft 26.3 client jar
#   MC_LIBS  its libraries folder
#   MC_JAVA  a Java 25+ JDK
# Whole worlds are written SEED:RADIUS@X,Z[:DIMENSION]. Small ones hold a case that others miss: 4 mobs above and below y 0 in one chunk, 12 a border section
# without light in the End, 13 a tie between two biomes of the Nether. tools/sweep.sh compares many more.
# After the builds, independent lanes run side by side. Each prints its results once all are done, and one failure fails everything.
# What Oracle prints depends only on the jar, the libraries, the JDK, the oracles and their inputs, so it is kept in a cache named after their hash.
#   PARITY_FRESH=1  computes it again
set -euo pipefail
cd "$(dirname "$0")/.."
ref="$HOME/.local/share/tacz-reference/bench"
MC_JAR="${MC_JAR:-$ref/minecraft/versions/26.3/26.3.jar}"
MC_LIBS="${MC_LIBS:-$ref/minecraft/libraries}"
MC_JAVA="${MC_JAVA:-$ref/jdk}"
blood="${BLOOD:-$HOME/.blood/bin/blood}"
cache="${XDG_CACHE_HOME:-$HOME/.cache}/crimson-parity"
long_options="-XX:+UseParallelGC"
export JDK_JAVA_OPTIONS="${JDK_JAVA_OPTIONS:--XX:TieredStopAtLevel=1 -XX:+UseSerialGC}"
seed=42
radius=6
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT

cp="$MC_JAR:$(find "$MC_LIBS" -name '*.jar' | paste -sd:)"
"$blood" build minecraft.main -o "$out/crimson" &
build=$!
"$MC_JAVA/bin/javac" -encoding UTF-8 -proc:none -cp "$cp" -d "$out" tools/*.java
(cd "$out" && "$MC_JAVA/bin/jar" xf "$MC_JAR" data/minecraft/worldgen data/minecraft/structure data/minecraft/tags/block data/minecraft/tags/worldgen data/minecraft/dimension_type data/minecraft/loot_table data/minecraft/recipe data/minecraft/block_transformer data/minecraft/predicate data/minecraft/tags/item data/minecraft/timeline data/minecraft/tags/timeline)
wait "$build"
mkdir -p "$out/saves" "$out/sizes" "$out/far" "$cache"
key="$({ find "$MC_LIBS" -name '*.jar' -printf '%f %s\n' | LC_ALL=C sort; "$MC_JAVA/bin/java" -version 2>&1; echo "$JDK_JAVA_OPTIONS"; sha256sum < "$MC_JAR"; sha256sum tools/*.java parity/*.txt; } | sha256sum | cut -c1-32)"
find "$cache" -type f -mtime +30 -delete

compare() {
    local lane="$1"
    shift
    local kept="$cache/$key.$lane" java=""
    if [ -z "${PARITY_FRESH:-}" ] && [ -s "$kept" ]; then
        cp "$kept" "$out/$lane.java"
    else
        "$MC_JAVA/bin/java" -cp "$out:$cp" Oracle parity "$@" > "$out/$lane.java" 2> "$out/$lane.log" &
        java=$!
    fi
    "$out/crimson" parity "$out/data" parity "$@" > "$out/$lane.blood"
    if [ -n "$java" ]; then
        wait "$java" || { tail -30 "$out/$lane.log"; exit 1; }
        cp "$out/$lane.java" "$kept.$$" && mv "$kept.$$" "$kept"
    fi
    local total
    total=$(wc -l < "$out/$lane.java")
    [ "$total" -gt 0 ] || { echo "the Java reference is empty"; exit 1; }
    if cmp -s "$out/$lane.java" "$out/$lane.blood"; then
        echo "parity of $*: $total values, all bit-identical"
    else
        echo "differences by category (Java: $total lines, Blood: $(wc -l < "$out/$lane.blood")):"
        { diff "$out/$lane.java" "$out/$lane.blood" || true; } | awk '/^[<>]/{n[$1" "$2]++} END{for(k in n) print n[k], k}' | sort -nr | head -30
        { diff "$out/$lane.java" "$out/$lane.blood" || true; } | head -12
        exit 1
    fi
}

whole() {
    local lane="$1" worlds=() world whole_seed square only
    shift
    for world in "$@"; do
        IFS=: read -r whole_seed square only <<< "$world"
        "$out/crimson" world "$out/data" "$whole_seed" "$out/saves/whole$whole_seed" "${square%@*}" --at "${square#*@}" ${only:+--dimension "$only"} > /dev/null
        worlds+=("saves/whole$whole_seed" "$square")
    done
    (cd "$out" && "$MC_JAVA/bin/java" -cp "$out:$cp" WholeOracle "${worlds[@]}" > "whole_$lane.log" 2>&1) \
        || { grep -v WARNING "$out/whole_$lane.log" | tail -30; exit 1; }
    grep -oE 'whole: .*' "$out/whole_$lane.log"
}

numbers() { compare numbers numbers; }

ground() { compare ground ground; }

structures() { compare structures structures; }

corners() { whole corners 4:1@0,3:overworld 12:1@-2,-3:end 13:1@0,4:nether; }

mobs() { MC_JAVA="$MC_JAVA" ./tools/mobs.sh "$out" "$cp" "$MC_JAR"; }

items() { MC_JAVA="$MC_JAVA" ./tools/items.sh "$out" "$cp" "$MC_JAR"; }

sound() { MC_JAVA="$MC_JAVA" ./tools/sound.sh "$out" "$cp" "$MC_JAR" "$cache/$key"; }

gui() { MC_JAVA="$MC_JAVA" ./tools/gui.sh "$out" "$cp" "$MC_JAR"; }

play() { compare play play; }

menus() {
    (cd "$out" && "$MC_JAVA/bin/jar" xf "$MC_JAR" data/minecraft/context_int_provider data/minecraft/context_float_provider data/minecraft/enchantment data/minecraft/tags/enchantment \
        data/minecraft/tags/instrument data/minecraft/loot_table/chests data/minecraft/loot_table/barrels data/minecraft/loot_table/dispensers data/minecraft/loot_table/pots)
    compare menus menus
}
alive() { compare alive alive; }

bodies() { compare bodies bodies; }

tools() { compare tools tools; }

creatures() { compare creatures creatures; }

pistons() { compare pistons pistons; }

saves() { MC_JAVA="$MC_JAVA" ./tools/save.sh "$out" "$cp"; }

features() { compare features features more_features spawn; }

view() { MC_JAVA="$MC_JAVA" ./tools/view.sh "$out" "$cp" "$MC_JAR"; }

decorated() { whole decorated 25:4@0,0; }

settled() { whole settled 23:4@0,0; }

world() {
    "$out/crimson" world "$out/data" "$seed" "$out/saves/crimson" "$radius" --bare &
    local save=$!
    "$out/crimson" parity-world "$out/data" "$seed" "$radius" "$out/sizes" > "$out/world_blood.txt"
    wait "$save"
    (cd "$out" && JDK_JAVA_OPTIONS="$long_options" "$MC_JAVA/bin/java" -cp "$out:$cp" WorldOracle saves/crimson "$radius" sizes world_java.txt > world.log 2>&1) \
        || { grep -v WARNING "$out/world.log" | tail -30; exit 1; }
    if cmp -s "$out/world_java.txt" "$out/world_blood.txt"; then
        echo "saved world: $(wc -l < "$out/world_java.txt") values read by the game, all bit-identical"
        grep -oE '(generated|server): .*' "$out/world.log"
    else
        echo "the game reads the saved world differently:"
        { diff "$out/world_java.txt" "$out/world_blood.txt" || true; } | head -12
        exit 1
    fi
}

far() {
    local lane="$1" far_seed="$2" preset="minecraft:$3"
    "$out/crimson" world "$out/data" "$far_seed" "$out/saves/$far_seed" 0 --preset "$preset" --bare > /dev/null
    "$out/crimson" parity-far "$out/data" "$far_seed" "$out/far/$far_seed" 12 "$preset"
    (cd "$out" && JDK_JAVA_OPTIONS="$long_options" "$MC_JAVA/bin/java" -cp "$out:$cp" WorldOracle far "saves/$far_seed" "$preset" "far/$far_seed" > "$lane.log" 2>&1) \
        || { grep -v WARNING "$out/$lane.log" | tail -30; exit 1; }
    grep -oE 'generated: .*' "$out/$lane.log"
}

far_normal() { far far_normal 0 normal; }

far_amplified() { far far_amplified -4172144997902289642 amplified; }

far_large() { far far_large 987654321 large_biomes; }

light() { MC_JAVA="$MC_JAVA" ./tools/light.sh "$out" "$cp"; }

mesh() { MC_JAVA="$MC_JAVA" ./tools/mesh.sh "$out" "$cp" "$MC_JAR"; }

lanes=(numbers ground structures corners play alive tools pistons bodies menus creatures saves features view decorated world settled far_normal far_amplified far_large light mesh mobs items sound gui)
jobs=()
for lane in "${lanes[@]}"; do
    (SECONDS=0; "$lane"; echo "$lane: done in $SECONDS s") > "$out/$lane.lane" 2>&1 &
    jobs+=("$!")
done
failed=()
for i in "${!lanes[@]}"; do
    wait "${jobs[$i]}" || failed+=("${lanes[$i]}")
    cat "$out/${lanes[$i]}.lane"
done
if [ "${#failed[@]}" -gt 0 ]; then
    echo "comparisons that failed: ${failed[*]}"
    exit 1
fi
