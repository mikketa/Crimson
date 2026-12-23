#!/usr/bin/env bash
# Compares everything about sound with the client's own classes, without ever opening an audio device: the game's OpenAL plays on its loopback device.
# Called by parity.sh. Arguments: its working folder, with `crimson`, the compiled oracles and the data, the class path, the client jar, then where to keep
# what the client answers, so that it is asked once.
#   MC_ASSETS        the assets folder of the launcher, with indexes and objects
#   MC_ASSETS_INDEX  the number of the index of 26.3 in it
# Blocks, steps and nature need no asset. The rest is skipped when a sound of the index is missing.
set -euo pipefail
out="$1"
cp="$2"
jar="$3"
kept="$4"
assets="${MC_ASSETS:-$HOME/.local/share/tacz-reference/bench/minecraft/assets}"
index="${MC_ASSETS_INDEX:-34}"
here="$(cd "$(dirname "$0")" && pwd)/sound"
work="$out/sound"
mkdir -p "$work/classes" "$work/muted" "$work/home" "$work/lwjgl"
touch "$work/none.conf"
kept="$kept.sound.$({ cat "$here"/*.java "$here"/stubs/*.java; cat "$assets/indexes/$index.json" 2> /dev/null || true; } | sha256sum | cut -c1-16)"
(cd "$work/muted" && "$MC_JAVA/bin/jar" xf "$jar" com/mojang/blaze3d/audio)
"$MC_JAVA/bin/javac" -encoding UTF-8 -proc:none -XDsuppressNotes -cp "$cp" -d "$work/muted" "$here"/stubs/*.java
"$MC_JAVA/bin/javac" -encoding UTF-8 -proc:none -XDsuppressNotes -cp "$work/muted:$out:$cp" -d "$work/classes" "$here"/*.java

ask() {
    local part="$1" path="$work/muted:$work/classes:$out:$cp" extra=()
    shift
    if [ "$part" = mixer ]; then
        path="$work/classes:$out:$cp"
        extra=("-Dorg.lwjgl.system.SharedLibraryExtractPath=$work/lwjgl" --enable-native-access=ALL-UNNAMED)
    fi
    [ -z "${PARITY_FRESH:-}" ] && [ -s "$kept.$part" ] && { cp "$kept.$part" "$work/$part.java"; return; }
    (cd "$work" && ALSOFT_DRIVERS=null ALSOFT_CONF="$work/none.conf" HOME="$work/home" XDG_CONFIG_HOME="$work/home" "$MC_JAVA/bin/java" \
        -XX:TieredStopAtLevel=1 -XX:ActiveProcessorCount=2 "${extra[@]}" -cp "$path" SoundOracle "$work/$part.java" "$part" "$@" > "$work/$part.log" 2>&1) \
        || { grep -v WARN "$work/$part.log" | tail -30; exit 1; }
    cp "$work/$part.java" "$kept.$part.$$" && mv "$kept.$part.$$" "$kept.$part"
}

same() {
    local part="$1"
    shift
    "$out/crimson" parity-sound "$part" "$@" > "$work/$part.blood"
    [ -s "$work/$part.java" ] || { echo "the client said nothing about $part"; exit 1; }
    if ! cmp -s "$work/$part.java" "$work/$part.blood"; then
        echo "the client does something else with $part:"
        { diff "$work/$part.java" "$work/$part.blood" || true; } | cut -c1-200 | head -12
        exit 1
    fi
    echo "sound, $part: $(wc -l < "$work/$part.java") values, identical to those of the client"
}

for part in blocks steps nature; do
    ask "$part" "$jar"
    same "$part" "$out/data"
done

why=""
if [ ! -f "$assets/indexes/$index.json" ]; then
    why="$assets/indexes/$index.json is missing"
else
    why="$(python3 -I - "$assets" "$index" "$work/ogg.txt" << 'END'
import json, os, sys
assets, index, chosen = sys.argv[1:]
objects = json.load(open(f"{assets}/indexes/{index}.json"))["objects"]
wanted = sorted(k for k in objects if k == "minecraft/sounds.json" or k.startswith("minecraft/sounds/"))
hashes = [objects[k]["hash"] for k in wanted]
missing = sum(not os.path.isfile(f"{assets}/objects/{h[:2]}/{h}") for h in hashes)
if missing or not hashes:
    print(f"{missing} of the {len(hashes)} sounds of index {index} are missing in {assets}/objects")
open(chosen, "w").write("\n".join([objects[k]["hash"] for k in wanted if k.endswith(".ogg")][::97]) + "\n")
END
)"
fi
if [ -n "$why" ]; then
    echo "SKIPPED: decoding, choice, music, ambience and mixing of sounds ($why)"
    exit 0
fi
mapfile -t biomes < <(find "$out/data/minecraft/worldgen/biome" -name '*.json' -printf '%f\n' | sed 's/\.json$//' | LC_ALL=C sort)
ask decode "$assets/objects" "$work/ogg.txt"
same decode "$assets/objects" "$work/ogg.txt"
for part in library engine; do
    ask "$part" "$assets" "$index"
    same "$part" "$assets" "$index"
done
ask places "$assets" "$index" "$jar"
same places "$assets" "$index" "$out/data" "${biomes[@]}"
ask mixer "$assets" "$index"
"$out/crimson" parity-sound mixer "$assets" "$index" "$work/mixer.java" | tee "$work/mixer.blood"
if grep -q DIFFERENT "$work/mixer.blood" || [ ! -s "$work/mixer.blood" ]; then exit 1; fi
"$out/crimson" parity-sound hall "$assets" "$index" "$out/data" | sed 's/[0-9]*$//' > "$work/hall.blood"
if ! diff - "$work/hall.blood" << 'END'
hurt 
damage/fallsmall
step/stone
step/stone
dig/stone
block/wooden_door/open
dig/stone
heard true true
END
then
    echo "a player who falls, walks, places, opens a door and breaks isn't heard as expected"
    exit 1
fi