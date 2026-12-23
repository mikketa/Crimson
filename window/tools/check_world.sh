#!/usr/bin/env bash
# Plays in worlds that are kept. What is built must be there after closing the window, to the pixel, and after a trip to the other side of the world.
# Water that was flowing goes on. Worlds that are open elsewhere, damaged or of another version must be refused and stay as they were.
# A game killed after it saved by itself must leave a world that opens, with what was built before.
# It needs a graphics card, so verify.sh doesn't run it. Arguments: the folder made by build.sh, the assets folder, then the data folder.
# With MC_JAVA, MC_JAR and MC_LIBS, as for port/tools/parity.sh, real servers then open these worlds (port/tools/LivedOracle.java).
set -euo pipefail
[ $# -eq 3 ] || { echo "usage: check_world.sh BUILD ASSETS DATA"; exit 1; }
build="$(cd "$1" && pwd)"
assets="$2"
data="$3"
tools="$(cd "$(dirname "$0")/../../port/tools" && pwd)"
out="$build/worlds"
rm -rf "$out"
mkdir -p "$out"
start=(--seed 42 --time 6000 --fly --creative --at -88.5,69.2,-86.5 --items "stone=20,oak_stairs=4,chest=3,torch=5,water_bucket")
work="click left; look 0,60; click right; slot 2; look 60,50; click right; slot 3; look 120,50; click right; slot 4; look 180,50; click right; slot 5; look -60,50; click right; wait 60"
ticks=122
play() {
    world="$1"
    name="$2"
    shift 2
    "$build/crimson-window" offline "$assets" "$data" "$build/shaders" --world "$out/$world" --chunks 4 --size 640,360 --shot "$out/$name.bmp" "$@" > "$out/$name.txt"
}
sums() { (cd "$out/$1" && find . -type f ! -name session.lock -exec sha256sum {} + | sort -k 2); }
refused() {
    before="$(sums "$1")"
    if play "$1" refused; then echo "a world with $2 was opened"; exit 1; fi
    grep -q "$3" "$out/refused.txt" || { echo "no clear message for $2: $(cat "$out/refused.txt")"; exit 1; }
    [ "$before" = "$(sums "$1")" ] || { echo "a refused world with $2 was changed"; exit 1; }
}

play built first "${start[@]}" --do "$work; look 0,40; wait 40; tell"
cp -r "$out/built" "$out/kept"
play built again --time 6000 --do "wait $ticks; tell"
cmp "$out/first.txt" "$out/again.txt"
cmp "$out/first.bmp" "$out/again.bmp" || { echo "the world isn't the same once it is opened again"; exit 1; }
play built other --time 6000 --do "click left; look 0,60; press left; wait 10; release left; look 0,40; wait $((ticks - 16)); tell"
if cmp -s "$out/first.bmp" "$out/other.bmp"; then echo "nothing that was done shows"; exit 1; fi

play trip there "${start[@]}" --do "$work; go 300,120,300; wait 5; go -88.5,69.2,-86.5; wait 40; look 0,60; tell; look 0,40; wait 40; tell"
grep -q ": minecraft:stone," "$out/there.txt" || { echo "what was built is gone after a trip: $(cat "$out/there.txt")"; exit 1; }
play trip back --time 6000 --do "look 0,60; tell; look 0,40; wait $((ticks + 46)); tell"
cmp "$out/there.txt" "$out/back.txt"
cmp "$out/there.bmp" "$out/back.bmp" || { echo "a chunk that was left and found again isn't saved as it was"; exit 1; }

flow="click left; wait 200; slot 5; look -60,50; click right; wait 7"
play paused half "${start[@]}" --do "$flow"
play paused rest --do "wait 60"
play straight whole "${start[@]}" --do "$flow; wait 100"
for world in paused straight; do play "$world" "$world" --time 6000 --look -60,45 --do "wait 1; tell"; done
cmp "$out/paused.bmp" "$out/straight.bmp" || { echo "water doesn't go on flowing where it stopped"; exit 1; }

cp -r "$out/kept" "$out/locked"
python3 - "$out/locked/session.lock" <<'END' &
import fcntl, sys, time
f = open(sys.argv[1], "r+b")
fcntl.lockf(f, fcntl.LOCK_EX)
time.sleep(20)
END
holder=$!
sleep 1
refused locked "a lock" "already open"
kill "$holder"
cp -r "$out/kept" "$out/older"
python3 - "$out/older/level.dat" <<'END'
import gzip, struct, sys
b = gzip.open(sys.argv[1]).read()
i = b.index(b"\x03\x00\x0bDataVersion") + 14
gzip.open(sys.argv[1], "wb").write(b[:i] + struct.pack(">i", 4000) + b[i + 4:])
END
refused older "an older version" "data version 4000"
cp -r "$out/kept" "$out/cut"
truncate -s 100 "$out/cut/level.dat"
refused cut "a damaged level.dat" "decompressed"
cp -r "$out/kept" "$out/broken"
python3 - "$out/broken/dimensions/minecraft/overworld/region/r.-1.-1.mca" <<'END'
import sys
f = open(sys.argv[1], "r+b")
f.seek(4 * ((-6 & 31) + (-6 & 31) * 32))
at = int.from_bytes(f.read(3), "big") * 4096
f.seek(at + 40)
f.write(b"\xff" * 400)
END
refused broken "a damaged chunk" "Nothing was written"
mkdir -p "$out/other_things"
echo "not a world" > "$out/other_things/notes.txt"
refused other_things "other files" "no level.dat"

"$build/crimson-window" offline "$assets" "$data" "$build/shaders" --world "$out/killed" --chunks 4 --size 640,360 --shot "$out/never.bmp" \
    "${start[@]}" --do "$work$(printf '; wait 24000%.0s' {1..200})" > /dev/null &
game=$!
for _ in $(seq 600); do
    if [ -e "$out/killed/level.dat_old" ]; then break; fi
    sleep 0.5
done
[ -e "$out/killed/level.dat_old" ] || { echo "nothing is saved while playing"; kill "$game"; exit 1; }
sleep 2
kill -9 "$game"
wait "$game" 2> /dev/null || true
play killed found --time 6000 --do "wait $((ticks - 2)); look 0,40; wait 1; tell"
cmp "$out/first.txt" "$out/found.txt"

echo "worlds: built, closed and found again to the pixel, also after a trip and a crash; five bad worlds refused and unchanged"
if [ -n "${MC_JAVA:-}" ]; then
    cp="$MC_JAR:$(find "$MC_LIBS" -name '*.jar' | paste -sd:)"
    mkdir -p "$out/classes"
    "$MC_JAVA/bin/javac" -encoding UTF-8 -proc:none -nowarn -cp "$cp" -d "$out/classes" "$tools"/*.java 2> /dev/null
    server() { (cd "$out" && "$MC_JAVA/bin/java" -XX:ActiveProcessorCount=3 -cp "$out/classes:$cp" LivedOracle "$@" > server.log 2>&1) || { grep -v WARNING "$out/server.log" | tail -30; exit 1; }; }
    cp -r "$out/kept" "$out/made"
    rm -rf "$out/made/players" "$out/made/dimensions" "$out/made/level.dat_old"
    server make "$out/made"
    play made box --do "click left; look 0,28; press left; wait 90; release left; tell"
    for world in kept trip killed made; do
        server "$out/$world"
        [ "$world" != made ] || grep -q "with 5 stacks, 3 with components" "$out/server.log" || { echo "what was in a broken chest is lost, or what its stacks hold"; exit 1; }
        grep -oE 'lived: [0-9].*' "$out/server.log" | tail -1
        rm -rf "$out/$world-seen" "$out/$world-dark" "$out/$world-lives"
    done
fi
rm -rf "$out"
