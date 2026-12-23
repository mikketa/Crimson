#!/usr/bin/env bash
# Draws the same places with our shaders and with the client's own, and wants the same pixels. It needs a graphics card, so verify.sh doesn't run it.
# It compares shaders only: sections, matrices and colors come from Crimson both times, and tools/parity.sh of port/ compares those.
# Arguments: the folder made by build.sh, the assets folder, the data folder, then the client jar. Pictures stay in the `compared` folder.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
[ $# -eq 4 ] || { echo "usage: compare_shaders.sh BUILD ASSETS DATA CLIENT.jar"; exit 1; }
out="$1/compared"
mkdir -p "$out/original" "$out/plain"
python3 "$here/original_shaders.py" "$4" "$out/original"
python3 "$here/original_shaders.py" "$4" "$out/plain" position_tex
cp "$1/shaders/lights.vert.spv" "$out/original/"
cp "$1/shaders/lights.vert.spv" "$out/plain/"
count=0
draw() {
    local originals="$1"
    shift
    count=$((count + 1))
    "$build/crimson-window" offline "$assets" "$data" "$build/shaders" --shot "$out/$count.ours.bmp" "$@" > /dev/null
    "$build/crimson-window" offline "$assets" "$data" "$out/$originals" --shot "$out/$count.theirs.bmp" "$@" > /dev/null
    cmp "$out/$count.ours.bmp" "$out/$count.theirs.bmp" || { echo "the shaders differ: $*"; exit 1; }
}
build="$1"
assets="$2"
data="$3"
draw original --seed 42 --chunks 4 --at 8.5,90,8.5 --look 30,40 --walk 30
draw original --seed 42 --chunks 5 --at 8.5,60,8.5 --look 100,-20 --fade 0.6
draw original --seed 1 --chunks 5 --at 200.5,69,200.5 --look 90,-5 --time 12700
draw original --seed 1 --chunks 5 --at 200.5,69,200.5 --look -90,-40 --time 18000
draw plain --seed 1 --chunks 3 --at 200.5,69,200.5 --look 0,-85 --time 6000
draw original --seed 1 --chunks 4 --dimension nether --at 40.5,36,8.5 --look 220,10 --fade 0.6
draw original --seed 1 --chunks 4 --dimension end --look 40,-5 --details
draw original --seed 1 --chunks 3 --bare --fly --at 300.5,170,40.5 --look 60,-15 --time 5000
draw original --seed 1 --chunks 3 --bare --fly --at 300.5,194,40.5 --look 200,10 --time 13000
draw original --seed 7 --chunks 3 --dimension nether --time 173
draw original --seed 12 --chunks 3 --fly --at 165.5,68,46.5 --look 180,10
draw original --seed 1 --chunks 2 --dimension nether --fly --at 197,82.5,-24.5 --look 165,20
draw original --seed 3 --chunks 3 --fly --at 40.5,73,-9.5 --look 20,30
draw original --seed 12 --chunks 3 --fly --at 129.5,76.2,62 --look 200,15
draw original --seed 1 --chunks 3 --dimension nether --fly --at 13,34,47 --look 0,25
draw original --seed 3 --chunks 3 --dimension end --fly --at 1731,88,1077.6 --look -65,0
draw original --seed 42 --chunks 2 --bare --bar stone,diamond_sword,grass_block,oak_stairs,apple,red_stained_glass,torch,filled_map,slime_block
above=(--seed 42 --chunks 2 --fly --at -88.5,69.2,-86.5)
draw original "${above[@]}" --items iron_shovel,torch=5 --do "look 60,60;click left;press left;wait 6"
draw original "${above[@]}" --items chest --do "look 60,60;click left;click right;press left;wait 30"
draw original "${above[@]}" --items red_stained_glass=3,iron_pickaxe --do "look 60,60;click left;click right;press left;wait 8"
echo "shaders: $count pictures, identical with the client's own shaders"
