#!/usr/bin/env bash
# Compares the fonts, the languages, the widgets and the screens with those of the client, without opening a window.
# Called by parity.sh. Arguments: its working folder, with `crimson` and the compiled oracles, the class path, then the client jar.
# The oracle changes the format of the dates with the language: the code that reads it must stay interpreted.
# Other languages and the Unicode font are not in the jar: they come from the `assets` folder of the launcher, next to `versions`.
set -euo pipefail
out="$1"
cp="$2"
jar="$3"
index="${MC_INDEX:-$(find "$(dirname "$jar")/../../assets/indexes" -name '*.json' 2> /dev/null | sort -V | tail -1)}"
[ -n "$index" ] || { echo "the index of the launcher's assets is missing: give it in MC_INDEX"; exit 1; }
mkdir -p "$out/gui"
(cd "$out/gui" && "$MC_JAVA/bin/jar" xf "$jar" assets/minecraft/font assets/minecraft/lang assets/minecraft/atlases assets/minecraft/texts assets/minecraft/textures/font \
    assets/minecraft/textures/gui assets/minecraft/textures/mob_effect)
"$out/crimson" parity-gui "$out/gui/assets" "$index" > "$out/gui/blood.txt" &
blood=$!
(cd "$out/gui" && "$MC_JAVA/bin/java" -XX:TieredStopAtLevel=1 -XX:ActiveProcessorCount=2 -XX:CompileCommand=quiet \
    '-XX:CompileCommand=exclude,net/minecraft/client/gui/screens/worldselection/WorldSelectionList$WorldListEntry.<init>' -cp "$out:$cp" GuiOracle "$jar" "$index" java.txt > java.log 2>&1) \
    || { grep -v WARN "$out/gui/java.log" | tail -30; exit 1; }
wait "$blood"
if ! cmp -s "$out/gui/java.txt" "$out/gui/blood.txt"; then
    echo "the client draws its interface differently:"
    { diff "$out/gui/java.txt" "$out/gui/blood.txt" || true; } | awk '/^[<>]/{n[$1" "$2]++} END{for(k in n) print n[k], k}' | sort -nr | head -20
    { diff "$out/gui/java.txt" "$out/gui/blood.txt" || true; } | head -12
    exit 1
fi
echo "gui: $(wc -l < "$out/gui/java.txt") values, identical to those of the client"
