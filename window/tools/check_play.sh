#!/usr/bin/env bash
# Breaks and places blocks in a night without a window, then goes away and comes back: the picture and what is in sight must not change.
# A third game draws every section again at the end, to find those that a change should have drawn again. A last one touches nothing, and must differ.
# It needs a graphics card, so verify.sh doesn't run it. Arguments: the folder made by build.sh, the assets folder, then the data folder.
set -euo pipefail
[ $# -eq 3 ] || { echo "usage: check_play.sh BUILD ASSETS DATA"; exit 1; }
out="$1/played"
mkdir -p "$out"
work="look 30,60; click left; slot 2; press left; wait 40; release left; slot 3; look 60,60; click right; slot 1; look 100,60; click right"
end="look 60,55; tell"
play() {
    "$build/crimson-window" offline "$assets" "$data" "$build/shaders" --seed 42 --chunks 4 --time 14000 --fly --at -88.5,69.2,-86.5 \
        --items stone=64,iron_shovel,torch=16 --shot "$out/$1.bmp" --do "$2; $end" > "$out/$1.txt"
}
build="$1"
assets="$2"
data="$3"
home="go -88.5,69.2,-86.5"
play stays "$work; $home; wait 3; $home; wait 3"
play returns "$work; go 300,120,300; wait 3; $home; wait 3"
play redrawn "$work; $home; wait 3; $home; wait 3; redraw"
play untouched "click left; wait 55; $home; wait 3; $home; wait 3"
grep -q "minecraft:torch" "$out/stays.txt" || { echo "no torch where one was placed: $(cat "$out/stays.txt")"; exit 1; }
cmp "$out/stays.txt" "$out/returns.txt"
cmp "$out/stays.bmp" "$out/returns.bmp" || { echo "the world changed during the trip"; exit 1; }
cmp "$out/stays.bmp" "$out/redrawn.bmp" || { echo "a change left a section as it was"; exit 1; }
if cmp -s "$out/stays.bmp" "$out/untouched.bmp"; then echo "nothing that was done shows"; exit 1; fi
echo "play: blocks broken and placed, all drawn and still there after a trip, to the pixel"
