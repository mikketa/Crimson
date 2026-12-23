#!/usr/bin/env bash
# Compares many more whole worlds with real servers than parity.sh does: negative and huge seeds, other presets, places far from the middle.
# Arguments: worlds written SEED[:PRESET[:X,Z]], where X,Z is the chunk in the middle. Without arguments, the list below. RADIUS changes the size.
# MC_JAR, MC_LIBS, MC_JAVA and BLOOD are the same as in parity.sh. Three worlds run at once and each is deleted when it is done.
# It first makes the game itself give two answers for the biomes of one chunk, which explains tools/BiomeTies.java.
set -euo pipefail
cd "$(dirname "$0")/.."
ref="$HOME/.local/share/tacz-reference/bench"
MC_JAR="${MC_JAR:-$ref/minecraft/versions/26.3/26.3.jar}"
MC_LIBS="${MC_LIBS:-$ref/minecraft/libraries}"
export MC_JAVA="${MC_JAVA:-$ref/jdk}"
export RADIUS="${RADIUS:-4}"
blood="${BLOOD:-$HOME/.blood/bin/blood}"
worlds=("$@")
[ "$#" -gt 0 ] || worlds=(
    7 11 97 16 4 12 13 17 -1 -21 -77
    -123456789:normal:40,-12 555555555555:normal:-70,-70 8:normal:300,300 14:normal:-300,1200 1:normal:1000,-2000 18:normal:2500,2500
    4611686018427387904 9223372036854775807 -9007199254740993:normal:1870000,-1870000
    2:amplified -2147483649:amplified -8765432109876543:amplified 15:amplified:900,-40 1000003:amplified:62500,-62500 -19:amplified:-64000,-64000
    -9223372036854775808:amplified:-1200000,900000
    -31337:large_biomes 314159:large_biomes -5:large_biomes:-3000,70000 20:large_biomes:250000,-7 2147483648:large_biomes:1500000,3
)
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
export out
cp="$MC_JAR:$(find "$MC_LIBS" -name '*.jar' | paste -sd:)"
export cp
"$blood" build minecraft.main -o "$out/crimson"
"$MC_JAVA/bin/javac" -encoding UTF-8 -proc:none -nowarn -cp "$cp" -d "$out" tools/*.java
(cd "$out" && "$MC_JAVA/bin/jar" xf "$MC_JAR" data/minecraft/worldgen data/minecraft/structure data/minecraft/tags/block data/minecraft/tags/worldgen data/minecraft/dimension_type)

cd "$out"
mkdir ties
"$out/crimson" world data 13 ties/world 0 > /dev/null
"$MC_JAVA/bin/java" -cp "$out:$cp" BiomeTies ties/world 0 4 > ties.log 2>&1 || { tail -30 ties.log; exit 1; }
grep -oE 'ties: the game.*' ties.log
rm -rf ties

one() {
    local seed preset middle folder result=0
    IFS=: read -r seed preset middle <<< "$1"
    folder="$(mktemp -d "$out/world.XXXXXX")"
    middle="${middle:-0,0}"
    { "$out/crimson" world data "$seed" "$folder/world" "$RADIUS" --preset "${preset:-normal}" --at "$middle" \
        && "$MC_JAVA/bin/java" -cp "$out:$cp" WholeOracle "$folder/world" "$RADIUS@$middle"; } > "$folder.log" 2>&1 || result=1
    rm -rf "$folder"
    if [ "$result" = 0 ]; then
        echo "same: $1$(grep -oE 'the game changes its own world.*again, [0-9]+ times' "$folder.log" | sed 's/^/, but /' || true)"
    else
        echo "different: $1"
        grep -v WARNING "$folder.log" | tail -30
    fi
    return "$result"
}
export -f one
printf '%s\n' "${worlds[@]}" | xargs -P 3 -I{} bash -c 'one "$1"' _ {} || { echo "some worlds differ"; exit 1; }
echo "sweep: ${#worlds[@]} worlds, all the same"
