#!/usr/bin/env bash
# Compares the Blood port with Minecraft's own classes, bit for bit.
#   MC_JAR   Minecraft 26.3 client jar
#   MC_LIBS  its libraries folder
#   MC_JAVA  a Java 25+ JDK
set -euo pipefail
cd "$(dirname "$0")/.."
ref="$HOME/.local/share/tacz-reference/bench"
MC_JAR="${MC_JAR:-$ref/minecraft/versions/26.3/26.3.jar}"
MC_LIBS="${MC_LIBS:-$ref/minecraft/libraries}"
MC_JAVA="${MC_JAVA:-$ref/jdk}"
blood="${BLOOD:-$HOME/.blood/bin/blood}"
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT

cp="$MC_JAR:$(find "$MC_LIBS" -name '*.jar' | paste -sd:)"
"$MC_JAVA/bin/javac" -encoding UTF-8 -proc:none -cp "$cp" -d "$out" tools/*.java
"$MC_JAVA/bin/java" -cp "$out:$cp" Oracle parity/functions.txt > "$out/java.txt" 2> "$out/java.log" || { tail -30 "$out/java.log"; exit 1; }
"$blood" build minecraft.main -o "$out/crimson"
(cd "$out" && "$MC_JAVA/bin/jar" xf "$MC_JAR" data/minecraft/worldgen data/minecraft/tags/block)
"$out/crimson" parity "$out/data" parity/functions.txt > "$out/blood.txt"

total=$(wc -l < "$out/java.txt")
[ "$total" -gt 0 ] || { echo "the Java reference is empty"; exit 1; }
if cmp -s "$out/java.txt" "$out/blood.txt"; then
    echo "parity: $total values, all bit-identical"
else
    echo "differences by category (Java: $total lines, Blood: $(wc -l < "$out/blood.txt")):"
    { diff "$out/java.txt" "$out/blood.txt" || true; } | awk '/^[<>]/{n[$1" "$2]++} END{for(k in n) print n[k], k}' | sort -nr | head -30
    { diff "$out/java.txt" "$out/blood.txt" || true; } | head -12
    exit 1
fi
